package io.github.aleksamcode.collider.spark;

import io.github.aleksamcode.collider.engine.Particle;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Iterator;
import java.util.Objects;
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
import org.apache.spark.sql.types.Metadata;
import org.apache.spark.sql.types.MetadataBuilder;
import org.apache.spark.sql.types.StructType;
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
 */
public final class ParquetBeamStore {

  private static final String PARTITION = "partition";
  private static final String POSITION = "position";

  private static final String ENERGY = "energy";
  private static final String CHARGE = "charge";

  /**
   * Name of the snapshot's own piece of information: how many partitions the beam had. It is kept
   * in the files' schema, attached to the partition column, so it is saved and replaced together
   * with the particles. It cannot be worked out from the particles, because partitions may be
   * empty.
   */
  private static final String PARTITION_COUNT = "beamPartitions";

  /** Positions use the low bits of a sort key and the partition the bits above them. */
  private static final int POSITION_BITS = 40;

  private final SparkSession spark;

  /** Creates a store that reads and writes through the given Spark session. */
  public ParquetBeamStore(SparkSession spark) {
    this.spark = Objects.requireNonNull(spark, "spark");
  }

  /**
   * Saves a beam, replacing any snapshot already at the location.
   *
   * <p>The new snapshot is first written in full next to the location, and only then put in its
   * place. A snapshot already there is therefore still readable while the new one is written, which
   * makes it safe to save a beam that was loaded from the same location, and it is kept if the save
   * fails.
   *
   * <p>An RDD loaded from the location reads its files when it is computed, so it must not be used
   * again after a new snapshot has been saved there.
   *
   * @param beam the beam to save, for example {@link SparkBeamRunner#beam()}
   * @param location the URI of the folder to write. The names {@code location.staging} and {@code
   *     location.previous} next to it are used while saving.
   * @throws UncheckedIOException if the storage cannot be reached or the snapshot cannot be put in
   *     place
   */
  // Hadoop hands out one shared FileSystem per storage, which Spark uses too. Closing it here
  // would break every later read and write, so it is deliberately left open.
  @SuppressWarnings("PMD.CloseResource")
  public void save(JavaRDD<Particle> beam, String location) {
    Path target = new Path(location);
    Path staging = target.suffix(".staging");
    try {
      FileSystem files = target.getFileSystem(spark.sparkContext().hadoopConfiguration());
      write(beam, staging, files);
      replace(files, staging, target);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not save the snapshot at " + location, e);
    }
  }

  /** Writes a complete snapshot to the staging location, removing it again if that fails. */
  private void write(JavaRDD<Particle> beam, Path staging, FileSystem files) throws IOException {
    JavaRDD<Row> rows = beam.mapPartitionsWithIndex(new ToRows(), true);
    boolean written = false;
    try {
      spark
          .createDataFrame(rows, schema(beam.getNumPartitions()))
          .write()
          .mode(SaveMode.Overwrite)
          .parquet(staging.toString());
      written = true;
    } finally {
      if (!written) {
        files.delete(staging, true);
      }
    }
  }

  /**
   * Puts the staged snapshot in place. A snapshot already there is moved aside first and only
   * deleted once the new one is in place; if that fails, it is moved back.
   */
  private static void replace(FileSystem files, Path staging, Path target) throws IOException {
    Path previous = target.suffix(".previous");
    files.delete(previous, true);
    boolean hadPrevious = files.exists(target);
    if (hadPrevious) {
      move(files, target, previous);
    }
    try {
      move(files, staging, target);
    } catch (IOException e) {
      if (hadPrevious) {
        move(files, previous, target);
      }
      throw e;
    }
    files.delete(previous, true);
  }

  private static void move(FileSystem files, Path from, Path to) throws IOException {
    if (!files.rename(from, to)) {
      throw new IOException("Could not move " + from + " to " + to);
    }
  }

  /**
   * Loads a saved beam in the layout it was saved in.
   *
   * @param location the URI of the folder a beam was saved to
   * @throws IllegalArgumentException if the location does not hold a snapshot saved by this class,
   *     or the snapshot holds no particles
   */
  public JavaRDD<Particle> load(String location) {
    Dataset<Row> rows = spark.read().parquet(location);
    int partitions = partitionCount(rows.schema(), location);
    if (rows.isEmpty()) {
      throw new IllegalArgumentException("The snapshot at " + location + " holds no particles");
    }
    return rows.select(PARTITION, POSITION, ENERGY, CHARGE)
        .javaRDD()
        .mapToPair(new ToKeyedParticle())
        .repartitionAndSortWithinPartitions(new SavedLayout(partitions))
        .values();
  }

  /** The layout of the files, with the beam's partition count recorded in it. */
  private static StructType schema(int partitions) {
    Metadata count = new MetadataBuilder().putLong(PARTITION_COUNT, partitions).build();
    return new StructType()
        .add(PARTITION, DataTypes.IntegerType, false, count)
        .add(POSITION, DataTypes.LongType, false)
        .add(ENERGY, DataTypes.DoubleType, false)
        .add(CHARGE, DataTypes.DoubleType, false);
  }

  /** Reads the beam's partition count back from the files' schema. */
  private static int partitionCount(StructType schema, String location) {
    if (schema.getFieldIndex(PARTITION).isEmpty()
        || !schema.apply(PARTITION).metadata().contains(PARTITION_COUNT)) {
      throw new IllegalArgumentException(
          "The files at " + location + " are not a beam snapshot saved by this version");
    }
    return Math.toIntExact(schema.apply(PARTITION).metadata().getLong(PARTITION_COUNT));
  }

  private static long sortKey(int partition, long position) {
    return ((long) partition << POSITION_BITS) | position;
  }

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
