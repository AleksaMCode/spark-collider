package io.github.aleksamcode.collider.spark;

import io.github.aleksamcode.collider.engine.Particle;
import java.util.Iterator;
import java.util.Objects;
import org.apache.spark.Partitioner;
import org.apache.spark.api.java.JavaRDD;
import org.apache.spark.api.java.function.Function2;
import org.apache.spark.api.java.function.PairFunction;
import org.apache.spark.sql.Dataset;
import org.apache.spark.sql.Row;
import org.apache.spark.sql.RowFactory;
import org.apache.spark.sql.SaveMode;
import org.apache.spark.sql.SparkSession;
import org.apache.spark.sql.functions;
import org.apache.spark.sql.types.DataTypes;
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
 * puts each particle back in the same place. A simulation continued from a snapshot therefore gives
 * exactly the results it would have given without the interruption.
 */
public final class ParquetBeamStore {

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

  private final SparkSession spark;

  /** Creates a store that reads and writes through the given Spark session. */
  public ParquetBeamStore(SparkSession spark) {
    this.spark = Objects.requireNonNull(spark, "spark");
  }

  /**
   * Saves a beam, replacing any snapshot already at the location.
   *
   * @param beam the beam to save, for example {@link SparkBeamRunner#beam()}
   * @param location the URI of the folder to write
   */
  public void save(JavaRDD<Particle> beam, String location) {
    JavaRDD<Row> rows = beam.mapPartitionsWithIndex(new ToRows(), true);
    spark.createDataFrame(rows, SCHEMA).write().mode(SaveMode.Overwrite).parquet(location);
  }

  /**
   * Loads a saved beam in the layout it was saved in.
   *
   * @param location the URI of the folder a beam was saved to
   * @throws IllegalArgumentException if the snapshot holds no particles
   */
  public JavaRDD<Particle> load(String location) {
    Dataset<Row> rows = spark.read().schema(SCHEMA).parquet(location);
    Row last = rows.agg(functions.max(PARTITION)).first();
    if (last.isNullAt(0)) {
      throw new IllegalArgumentException("The snapshot at " + location + " holds no particles");
    }
    int partitions = last.getInt(0) + 1;
    return rows.javaRDD()
        .mapToPair(new ToKeyedParticle())
        .repartitionAndSortWithinPartitions(new SavedLayout(partitions))
        .values();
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
