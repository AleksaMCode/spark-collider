package io.github.aleksamcode.collider.spark;

import io.github.aleksamcode.collider.engine.AbstractBeamRunner;
import io.github.aleksamcode.collider.engine.BeamReport;
import io.github.aleksamcode.collider.engine.CollisionEvent;
import io.github.aleksamcode.collider.engine.CumulativeDistribution;
import io.github.aleksamcode.collider.engine.Decay;
import io.github.aleksamcode.collider.engine.Particle;
import io.github.aleksamcode.collider.engine.Reservoir;
import io.github.aleksamcode.collider.engine.Rng;
import io.github.aleksamcode.collider.engine.RunStatistics;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.engine.SummaryOptions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.random.RandomGenerator;
import org.apache.spark.HashPartitioner;
import org.apache.spark.api.java.JavaPairRDD;
import org.apache.spark.api.java.JavaRDD;
import org.apache.spark.api.java.JavaSparkContext;
import org.apache.spark.broadcast.Broadcast;
import org.apache.spark.storage.StorageLevel;

/**
 * Runs a simulation on Spark, with the beam spread over the cluster as an RDD.
 *
 * <p>Each run is a fixed, small number of Spark jobs, whatever the size of the beam:
 *
 * <ol>
 *   <li>The beam is redistributed at random over the partitions, and every partition runs all of
 *       the run's bunch crossings among its own particles.
 *   <li>Every partition sends a small digest to the driver, which combines them into the run's
 *       summary.
 *   <li>The driver decides how many seeds each partition supplies, and the partitions draw them.
 *   <li>The seeds are shared with every executor, and each partition creates its part of the next
 *       beam from them.
 * </ol>
 *
 * <p>A simulation is reproducible: the same configuration, seed and number of partitions give the
 * same results on any cluster.
 *
 * <p>The results are close to those of the single-threaded runner but not statistically identical.
 * That runner pairs particles across the whole beam, while this one pairs them within partitions.
 * The rule that one particle collides twice when the count is odd also applies to every partition
 * separately here, so a crossing can have up to one extra collision per partition.
 *
 * <p>The seed particles of a run pass through the driver, so {@code numberOfSeeds} of them must fit
 * in its memory. The beam itself never does. The runner does not own the Spark context; closing the
 * runner only releases what it cached.
 */
public final class SparkBeamRunner extends AbstractBeamRunner implements AutoCloseable {

  /** Extra stream keys for the driver-side merges of the particle and collision samples. */
  private static final long MERGE_SAMPLE = -1;

  private static final long MERGE_COLLISIONS = -2;

  private final JavaSparkContext spark;
  private final int partitions;
  private final StorageLevel storageLevel = StorageLevel.MEMORY_AND_DISK();

  /** The current beam, cached on the executors. */
  private JavaRDD<Particle> beam;

  /**
   * Whether this runner cached the current beam, and so is the one to release it. False only for a
   * saved beam that its caller had already cached.
   */
  private boolean beamCachedHere = true;

  private long beamSize;

  /** The seeds the current beam was created from; kept so lost partitions can be rebuilt. */
  private Broadcast<List<Particle>> seeds;

  /** The partitions after this run's bunch crossings; only cached while a run is in progress. */
  private JavaRDD<PartitionResult> collided;

  private List<PartitionDigest> digests = List.of();

  /** Starts a new simulation with a beam created on the executors by the configured source. */
  public SparkBeamRunner(
      JavaSparkContext spark,
      SimulationConfig config,
      SummaryOptions options,
      SparkRunnerOptions sparkOptions) {
    super(config, options, 0);
    this.spark = Objects.requireNonNull(spark, "spark");
    this.partitions = sparkOptions.partitionsFor(config.beamSize());
    this.beamSize = config.beamSize();
    this.seeds = spark.broadcast(List.of());
    this.collided = spark.emptyRDD();
    this.beam =
        spark
            .parallelize(PartitionLayout.indexes(partitions), partitions)
            .mapPartitionsWithIndex(
                new CreateBeamPartition(
                    config.source(), beamSize, partitions, config.seed(), STREAM_SOURCE),
                true)
            .persist(storageLevel);
  }

  /**
   * Continues a simulation from a snapshot loaded with {@link ParquetBeamStore#load(String)}. The
   * snapshot carries the number of completed runs, so nothing else has to be remembered. Given the
   * configuration and options the simulation was started with, the continued simulation gives
   * exactly the results it would have given without the interruption.
   */
  public SparkBeamRunner(
      JavaSparkContext spark,
      SimulationConfig config,
      SummaryOptions options,
      SparkRunnerOptions sparkOptions,
      BeamSnapshot snapshot) {
    this(spark, config, options, sparkOptions, snapshot.beam(), snapshot.completedRuns());
  }

  /**
   * Continues a simulation from a saved beam. Given the configuration and options the simulation
   * was started with, a beam restored in the layout it was saved in, and the number of runs it had
   * completed when the beam was saved, the continued simulation gives exactly the results it would
   * have given without the interruption.
   *
   * @param savedBeam the beam to continue with. The runner caches it, unless the caller already
   *     has: a storage level chosen by the caller is kept, and that cache is left for the caller to
   *     release.
   * @param completedRuns number of runs the simulation had completed when the beam was saved, that
   *     is {@link #completedRuns()} at that moment. The next run is numbered one higher, and its
   *     random streams depend on that number, so a different value gives different results. A beam
   *     loaded as a {@link BeamSnapshot} brings this number with it.
   */
  public SparkBeamRunner(
      JavaSparkContext spark,
      SimulationConfig config,
      SummaryOptions options,
      SparkRunnerOptions sparkOptions,
      JavaRDD<Particle> savedBeam,
      int completedRuns) {
    super(config, options, completedRuns);
    this.spark = Objects.requireNonNull(spark, "spark");
    this.seeds = spark.broadcast(List.of());
    this.collided = spark.emptyRDD();
    // Spark refuses to change the storage level of an RDD that already has one.
    this.beamCachedHere = savedBeam.getStorageLevel().equals(StorageLevel.NONE());
    this.beam = savedBeam;
    this.beamSize =
        beamCachedHere
            ? Staging.cacheAndCount(savedBeam, storageLevel, () -> seeds.destroy(false))
            : savedBeam.count();
    if (beamSize < 2) {
      releaseBeam();
      seeds.destroy(false);
      throw new IllegalArgumentException("A beam needs at least 2 particles");
    }
    // The same number a new simulation with this configuration uses, whatever the size of the
    // saved beam: injected particles do not change it, so a continued simulation collides in
    // the same layout as the one it continues.
    this.partitions = sparkOptions.partitionsFor(config.beamSize());
  }

  @Override
  protected void runCrossings(int run) {
    // Left over only if an earlier attempt at this run failed after its crossings.
    collided.unpersist(false);
    JavaRDD<Particle> mixed =
        JavaPairRDD.fromJavaRDD(
                beam.mapPartitionsWithIndex(
                    new AssignRandomPartition(partitions, config.seed(), run, STREAM_SHUFFLE),
                    false))
            .partitionBy(new HashPartitioner(partitions))
            .values();
    collided =
        mixed
            .mapPartitionsWithIndex(
                new CollidePartition(config, options, run, STREAM_CROSSINGS, STREAM_SAMPLING), true)
            .persist(storageLevel);
    // Collected in partition order, so that combining them on the driver is reproducible.
    digests = collided.map(PartitionResult::digest).collect();
  }

  @Override
  protected BeamReport measure(int run) {
    RunStatistics statistics = new RunStatistics(options.histogramBins());
    Reservoir<Particle> sample = new Reservoir<>(options.sampleSize());
    Reservoir<CollisionEvent> collisions = new Reservoir<>(options.exampleCollisions());
    RandomGenerator sampleRng = Rng.forStream(config.seed(), run, STREAM_SAMPLING, MERGE_SAMPLE);
    RandomGenerator collisionRng =
        Rng.forStream(config.seed(), run, STREAM_SAMPLING, MERGE_COLLISIONS);
    for (PartitionDigest digest : digests) {
      statistics.merge(digest.statistics());
      sample = sample.merge(digest.sample(), sampleRng);
      collisions = collisions.merge(digest.collisions(), collisionRng);
    }
    return new BeamReport(statistics, sample.items(), collisions.items());
  }

  @Override
  protected List<Particle> selectSeeds(int run) {
    List<Integer> counts = seedsPerPartition(run);
    return collided
        .mapPartitionsWithIndex(
            new DrawSeeds(config.selectionWeight(), counts, config.seed(), run, STREAM_SELECTION),
            true)
        .collect();
  }

  /**
   * Decides how many seeds each partition supplies, by drawing a partition for every seed with
   * probability proportional to the partitions' total weights.
   */
  private List<Integer> seedsPerPartition(int run) {
    // Totals are compared on a common scale, so large weights cannot overflow on the way.
    double[] weights =
        WeightTotal.onCommonScale(digests.stream().map(PartitionDigest::weight).toList());
    if (Arrays.stream(weights).allMatch(weight -> weight == 0.0)) {
      // No particle carries any weight, so every particle is equally likely: partitions are
      // then weighted by how many particles they hold.
      weights = digests.stream().mapToDouble(PartitionDigest::count).toArray();
    }
    CumulativeDistribution distribution = CumulativeDistribution.of(weights);
    RandomGenerator rng = rng(run, STREAM_SELECTION);
    int[] counts = new int[weights.length];
    for (int i = 0; i < config.numberOfSeeds(); i++) {
      counts[distribution.pick(rng)]++;
    }
    return Arrays.stream(counts).boxed().toList();
  }

  @Override
  protected void replaceBeam(int run, List<Particle> selected, Decay decay) {
    Broadcast<List<Particle>> nextSeeds = spark.broadcast(new ArrayList<>(selected));
    JavaRDD<Particle> next =
        spark
            .parallelize(PartitionLayout.indexes(partitions), partitions)
            .mapPartitionsWithIndex(
                new DecayPartition(
                    decay, nextSeeds, beamSize, partitions, config.seed(), run, STREAM_DECAY),
                true);
    // Creating the next beam now, while the seeds are at hand, lets everything from this run go.
    // The new beam depends only on its seeds, never on earlier beams, so its lineage stays short
    // however many runs a simulation has.
    //
    // If creating it fails, what was prepared for it is released and the current beam and its
    // seeds are left as they were, so the run can be tried again.
    Staging.cacheAndCount(next, storageLevel, () -> nextSeeds.destroy(false));
    release();
    beam = next;
    beamCachedHere = true;
    seeds = nextSeeds;
    digests = List.of();
  }

  /** Frees what this runner has cached on the executors. */
  private void release() {
    collided.unpersist(false);
    collided = spark.emptyRDD();
    releaseBeam();
    seeds.destroy(false);
  }

  /** Removes the current beam from the cache, if this runner put it there. */
  private void releaseBeam() {
    if (beamCachedHere) {
      beam.unpersist(false);
    }
  }

  @Override
  public long beamSize() {
    return beamSize;
  }

  /** A copy of the current beam, collected to the driver. Only suitable for beams that fit. */
  @Override
  public List<Particle> snapshot() {
    return beam.collect();
  }

  /** The current beam as an RDD, for saving it without bringing it to the driver. */
  public JavaRDD<Particle> beam() {
    return beam;
  }

  @Override
  public void inject(List<Particle> particles) {
    if (particles.isEmpty()) {
      return;
    }
    JavaRDD<Particle> grown = beam.union(spark.parallelize(new ArrayList<>(particles), 1));
    // If this fails, the beam is left as it was.
    beamSize = Staging.cacheAndCount(grown, storageLevel, () -> {});
    releaseBeam();
    beam = grown;
    beamCachedHere = true;
  }

  /** Releases what the runner cached on the executors. The Spark context stays open. */
  @Override
  public void close() {
    release();
  }
}
