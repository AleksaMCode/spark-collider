package io.github.aleksamcode.collider.spark;

import io.github.aleksamcode.collider.engine.Particle;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Serializable;
import java.io.UncheckedIOException;
import java.util.Iterator;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import org.apache.hadoop.fs.FileStatus;
import org.apache.hadoop.fs.FileSystem;
import org.apache.hadoop.fs.Path;
import org.apache.spark.Partitioner;
import org.apache.spark.api.java.JavaRDD;
import org.apache.spark.api.java.function.Function2;
import org.apache.spark.api.java.function.PairFunction;
import org.apache.spark.sql.Dataset;
import org.apache.spark.sql.Row;
import org.apache.spark.sql.RowFactory;
import org.apache.spark.sql.SaveMode;
import org.apache.spark.sql.SparkSession;
import org.apache.spark.sql.types.DataTypes;
import org.apache.spark.sql.types.StructType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import scala.Tuple2;

/**
 * Saves a beam as Parquet files and loads it again, so a simulation can be continued later.
 *
 * <p>A location is any URI Spark can write to, such as {@code s3a://bucket/simulation/run-50} for
 * S3-compatible storage. The executors write and read their own parts, so the beam never passes
 * through the driver.
 *
 * <p>A snapshot records where every particle was: its partition and its position in it. Loading
 * puts each particle back in the same place, in the same number of partitions, including empty
 * ones. A simulation continued from a snapshot therefore gives exactly the results it would have
 * given without the interruption.
 *
 * <p>A snapshot also records how many runs the simulation had completed, because the next run is
 * numbered from it and draws its random streams by that number. Loading returns it together with
 * the beam, so a runner created from a loaded snapshot carries on where the saved one stopped.
 *
 * <p>A location holds a small manifest file and, next to it, a folder with the particles. Saving
 * again writes a new folder and then replaces the manifest. The manifest is a single file, so it
 * changes in one step, also on object storage, where moving a folder does not. Until that step the
 * previous snapshot is complete and current, and after it the new one is. Nothing is ever moved, so
 * a save that fails or is cut short at any point leaves a snapshot that can be loaded.
 */
public final class ParquetBeamStore {

  private static final Logger LOG = LoggerFactory.getLogger(ParquetBeamStore.class);

  private static final String PARTITION = "partition";
  private static final String POSITION = "position";

  private static final StructType SCHEMA =
      new StructType()
          .add(PARTITION, DataTypes.IntegerType, false)
          .add(POSITION, DataTypes.LongType, false)
          .add("energy", DataTypes.DoubleType, false)
          .add("charge", DataTypes.DoubleType, false);

  /** Positions use the low bits of a sort key and the partition the bits above them. */
  private static final int POSITION_BITS = 40;

  /** Name of the manifest file. Spark ignores files with names that start with an underscore. */
  private static final String MANIFEST = "_snapshot";

  /** Start of the name of a folder of particles. The version number of the snapshot follows. */
  private static final String DATA_PREFIX = "data-";

  private static final String VERSION_KEY = "version";
  private static final String PARTITIONS_KEY = "partitions";
  private static final String COMPLETED_RUNS_KEY = "completedRuns";

  private final SparkSession spark;

  /** Creates a store that reads and writes through the given Spark session. */
  public ParquetBeamStore(SparkSession spark) {
    this.spark = Objects.requireNonNull(spark, "spark");
  }

  /**
   * Saves the current beam of a runner, with the number of runs it has completed, replacing any
   * snapshot already at the location. See {@link #save(JavaRDD, int, String)}.
   */
  public void save(SparkBeamRunner runner, String location) {
    save(runner.beam(), runner.completedRuns(), location);
  }

  /**
   * Saves a beam, replacing any snapshot already at the location.
   *
   * <p>The snapshot already there stays complete and current until the new one has been written in
   * full. That makes it safe to save a beam that was loaded from the same location, and the
   * previous snapshot is kept if the save fails.
   *
   * <p>An RDD loaded from the location reads its files when it is computed, so it must not be used
   * again after a new snapshot has been saved there. Saving to one location from two places at the
   * same time is not supported.
   *
   * @param beam the beam to save
   * @param completedRuns number of runs the simulation has completed, at least 0
   * @param location the URI of the folder to keep the snapshot in
   * @throws UncheckedIOException if the storage cannot be read or written. The snapshot that was
   *     there before is then still in place. Once the new snapshot is in place the save has
   *     succeeded: a problem removing the old data afterwards is logged as a warning, not thrown.
   */
  // Hadoop hands out one shared FileSystem per storage, which Spark uses too. Closing it would
  // break every later read and write, so it is deliberately left open.
  @SuppressWarnings("PMD.CloseResource")
  public void save(JavaRDD<Particle> beam, int completedRuns, String location) {
    if (completedRuns < 0) {
      throw new IllegalArgumentException("completedRuns must be >= 0 but was " + completedRuns);
    }
    Path root = new Path(location);
    try {
      FileSystem files = root.getFileSystem(spark.sparkContext().hadoopConfiguration());
      long version = readManifest(files, root).map(Manifest::version).orElse(0L) + 1;
      write(beam, dataFolder(root, version), files);
      // The one step that makes the new snapshot the current one.
      writeManifest(files, root, new Manifest(version, beam.getNumPartitions(), completedRuns));
      // From here on the save has succeeded, whatever happens to the tidying up.
      removeOtherVersions(files, root, version);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not save the snapshot at " + location, e);
    }
  }

  /**
   * Loads a saved beam in the layout it was saved in, with the number of runs its simulation had
   * completed.
   *
   * @param location the URI of the folder a beam was saved to
   * @throws IllegalArgumentException if there is no snapshot at the location, its manifest cannot
   *     be understood, or it holds no particles
   * @throws UncheckedIOException if the storage cannot be read
   */
  // See save: the shared FileSystem is deliberately left open.
  @SuppressWarnings("PMD.CloseResource")
  public BeamSnapshot load(String location) {
    Path root = new Path(location);
    Manifest manifest;
    try {
      FileSystem files = root.getFileSystem(spark.sparkContext().hadoopConfiguration());
      manifest =
          readManifest(files, root)
              .orElseThrow(
                  () -> new IllegalArgumentException("There is no beam snapshot at " + location));
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read the snapshot at " + location, e);
    }
    Dataset<Row> rows =
        spark.read().schema(SCHEMA).parquet(dataFolder(root, manifest.version()).toString());
    if (rows.isEmpty()) {
      throw new IllegalArgumentException("The snapshot at " + location + " holds no particles");
    }
    JavaRDD<Particle> beam =
        rows.javaRDD()
            .mapToPair(new ToKeyedParticle())
            .repartitionAndSortWithinPartitions(new SavedLayout(manifest.partitions()))
            .values();
    return new BeamSnapshot(beam, manifest.completedRuns());
  }

  private static Path dataFolder(Path root, long version) {
    return new Path(root, DATA_PREFIX + version);
  }

  /** Writes the particles to a folder, removing it again if that fails. */
  private void write(JavaRDD<Particle> beam, Path folder, FileSystem files) throws IOException {
    JavaRDD<Row> rows = beam.mapPartitionsWithIndex(new ToRows(), true);
    boolean written = false;
    try {
      // Overwriting clears anything a failed earlier attempt may have left in this folder.
      spark
          .createDataFrame(rows, SCHEMA)
          .write()
          .mode(SaveMode.Overwrite)
          .parquet(folder.toString());
      written = true;
    } finally {
      if (!written) {
        files.delete(folder, true);
      }
    }
  }

  /** Reads the manifest, if the location has one. */
  private static Optional<Manifest> readManifest(FileSystem files, Path root) throws IOException {
    Path file = new Path(root, MANIFEST);
    if (!files.exists(file)) {
      return Optional.empty();
    }
    Properties properties = new Properties();
    try (InputStream in = files.open(file)) {
      properties.load(in);
    }
    try {
      return Optional.of(
          new Manifest(
              Long.parseLong(properties.getProperty(VERSION_KEY, "")),
              Integer.parseInt(properties.getProperty(PARTITIONS_KEY, "")),
              Integer.parseInt(properties.getProperty(COMPLETED_RUNS_KEY, ""))));
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("The snapshot manifest at " + file + " is malformed", e);
    }
  }

  /** Replaces the manifest. Creating a file with overwrite is a single step on object storage. */
  private static void writeManifest(FileSystem files, Path root, Manifest manifest)
      throws IOException {
    Properties properties = new Properties();
    properties.setProperty(VERSION_KEY, Long.toString(manifest.version()));
    properties.setProperty(PARTITIONS_KEY, Integer.toString(manifest.partitions()));
    properties.setProperty(COMPLETED_RUNS_KEY, Integer.toString(manifest.completedRuns()));
    try (OutputStream out = files.create(new Path(root, MANIFEST), true)) {
      properties.store(out, "Spark Collider beam snapshot");
    }
  }

  /**
   * Deletes the particle folders of every version but the given one. This is tidying up after a
   * save that has already succeeded, so a failure here is logged and otherwise ignored: the folders
   * left behind are never read, and the next save tries again.
   */
  private static void removeOtherVersions(FileSystem files, Path root, long version) {
    String current = DATA_PREFIX + version;
    try {
      for (FileStatus entry : files.listStatus(root)) {
        String name = entry.getPath().getName();
        if (name.startsWith(DATA_PREFIX) && !name.equals(current)) {
          files.delete(entry.getPath(), true);
        }
      }
    } catch (IOException e) {
      LOG.warn(
          "The snapshot at {} was saved, but older data could not be removed."
              + " The next save will try again.",
          root,
          e);
    }
  }

  private static long sortKey(int partition, long position) {
    return ((long) partition << POSITION_BITS) | position;
  }

  /**
   * What a location says about its snapshot.
   *
   * @param version number of the snapshot, which names the folder holding its particles
   * @param partitions number of partitions the saved beam had, including empty ones
   * @param completedRuns number of runs the simulation had completed when it was saved
   */
  private record Manifest(long version, int partitions, int completedRuns)
      implements Serializable {}

  /** Turns the particles of a partition into rows that record where each one was. */
  private record ToRows() implements Function2<Integer, Iterator<Particle>, Iterator<Row>> {

    @Override
    public Iterator<Row> call(Integer partition, Iterator<Particle> particles) {
      return new Rows(partition, particles);
    }
  }

  /** Numbers the particles of a partition as they are read, without buffering them. */
  private static final class Rows implements Iterator<Row> {

    private final int partition;
    private final Iterator<Particle> particles;
    private long position;

    Rows(int partition, Iterator<Particle> particles) {
      this.partition = partition;
      this.particles = particles;
    }

    @Override
    public boolean hasNext() {
      return particles.hasNext();
    }

    @Override
    public Row next() {
      Particle particle = particles.next();
      Row row = RowFactory.create(partition, position, particle.energy(), particle.charge());
      position++;
      return row;
    }
  }

  /** Turns a saved row back into a particle, keyed by where it belongs. */
  private record ToKeyedParticle() implements PairFunction<Row, Long, Particle> {

    @Override
    public Tuple2<Long, Particle> call(Row row) {
      return new Tuple2<>(
          sortKey(row.getInt(0), row.getLong(1)), new Particle(row.getDouble(2), row.getDouble(3)));
    }
  }

  /** Sends every particle back to the partition it was saved from. */
  private static final class SavedLayout extends Partitioner {

    private static final long serialVersionUID = 1L;

    private final int partitions;

    SavedLayout(int partitions) {
      super();
      this.partitions = partitions;
    }

    @Override
    public int numPartitions() {
      return partitions;
    }

    @Override
    public int getPartition(Object key) {
      return (int) ((Long) key >>> POSITION_BITS);
    }
  }
}
