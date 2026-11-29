package io.github.aleksamcode.collider.spark;

import io.github.aleksamcode.collider.engine.BunchCrossing;
import io.github.aleksamcode.collider.engine.CollisionSampler;
import io.github.aleksamcode.collider.engine.Particle;
import io.github.aleksamcode.collider.engine.Reservoir;
import io.github.aleksamcode.collider.engine.Rng;
import io.github.aleksamcode.collider.engine.RunStatistics;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.engine.SummaryOptions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.random.RandomGenerator;
import org.apache.spark.api.java.function.Function2;

/**
 * Runs all bunch crossings of one run inside a partition, using the same collision code as the
 * single-threaded runner, and measures the result.
 *
 * @param config the simulation
 * @param options how much detail the digest carries
 * @param run the run being executed
 * @param crossingsStream key of the random stream for pairing particles
 * @param samplingStream key of the random stream for the samples
 */
record CollidePartition(
    SimulationConfig config,
    SummaryOptions options,
    long run,
    long crossingsStream,
    long samplingStream)
    implements Function2<Integer, Iterator<Particle>, Iterator<PartitionResult>> {

  /**
   * A fixed order for the particles of a partition. A shuffle delivers them in whatever order its
   * blocks arrive, so they are sorted before use to keep a simulation reproducible.
   */
  private static final Comparator<Particle> CANONICAL_ORDER =
      Comparator.comparingDouble(Particle::energy).thenComparingDouble(Particle::charge);

  @Override
  public Iterator<PartitionResult> call(Integer index, Iterator<Particle> incoming) {
    List<Particle> buffer = new ArrayList<>();
    incoming.forEachRemaining(buffer::add);
    Particle[] particles = buffer.toArray(Particle[]::new);
    Arrays.sort(particles, CANONICAL_ORDER);

    long seed = config.seed();
    CollisionSampler collisions =
        new CollisionSampler(
            options.exampleCollisions(), Rng.forStream(seed, run, samplingStream, index, 0));
    BunchCrossing.run(
        particles,
        config.crossingsPerRun(),
        config.scaling(),
        Rng.forStream(seed, run, crossingsStream, index),
        collisions);

    RunStatistics statistics = new RunStatistics(options.histogramBins());
    Reservoir<Particle> sample = new Reservoir<>(options.sampleSize());
    RandomGenerator sampleRng = Rng.forStream(seed, run, samplingStream, index, 1);
    double[] weights = new double[particles.length];
    for (int i = 0; i < particles.length; i++) {
      statistics.add(particles[i]);
      sample.add(particles[i], sampleRng);
      weights[i] = config.selectionWeight().weight(particles[i]);
    }
    PartitionDigest digest =
        new PartitionDigest(
            statistics, sample, collisions.reservoir(), WeightTotal.of(weights), particles.length);
    return List.of(new PartitionResult(Arrays.asList(particles), digest)).iterator();
  }
}
