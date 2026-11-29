package io.github.aleksamcode.collider.server.spark;

import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.engine.SummaryOptions;
import io.github.aleksamcode.collider.server.config.SparkSettings;
import io.github.aleksamcode.collider.server.config.StorageSettings;
import io.github.aleksamcode.collider.server.simulation.BeamSession;
import io.github.aleksamcode.collider.server.simulation.BeamSessions;
import io.github.aleksamcode.collider.spark.ParquetBeamStore;
import io.github.aleksamcode.collider.spark.SparkBeamRunner;
import io.github.aleksamcode.collider.spark.SparkRunnerOptions;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.apache.hadoop.fs.FileSystem;
import org.apache.hadoop.fs.Path;
import org.apache.spark.SparkConf;
import org.apache.spark.api.java.JavaSparkContext;
import org.apache.spark.sql.SparkSession;

/**
 * Runs beams on Spark and keeps their snapshots as Parquet files. The server is the Spark driver:
 * it holds one Spark session for as long as it runs, shared by every simulation.
 */
public final class SparkBeamSessions implements BeamSessions, AutoCloseable {

  private static final String APPLICATION_NAME = "spark-collider";

  private final SparkSession session;
  private final JavaSparkContext context;
  private final ParquetBeamStore store;

  /**
   * Uses an existing Spark session, which is closed together with this object.
   *
   * @param session a session set up to reach the storage the snapshots are kept in
   */
  public SparkBeamSessions(SparkSession session) {
    this.session = Objects.requireNonNull(session, "session");
    this.context = JavaSparkContext.fromSparkContext(session.sparkContext());
    this.store = new ParquetBeamStore(session);
  }

  /** Starts a Spark session with the given settings. */
  public static SparkBeamSessions start(SparkSettings spark, StorageSettings storage) {
    return new SparkBeamSessions(
        SparkSession.builder().config(configuration(spark, storage)).getOrCreate());
  }

  /**
   * The Spark configuration for the given settings: where Spark runs, and how it signs in to the
   * storage. Settings named {@code spark.*} given to the JVM as system properties are included, as
   * always with Spark.
   */
  public static SparkConf configuration(SparkSettings spark, StorageSettings storage) {
    SparkConf conf =
        new SparkConf()
            .setMaster(spark.master())
            .setAppName(APPLICATION_NAME)
            // The server has its own pages; Spark's would only take up another port.
            .setIfMissing("spark.ui.enabled", "false")
            .set("spark.hadoop.fs.s3a.endpoint.region", storage.region())
            .set("spark.hadoop.fs.s3a.access.key", storage.accessKey())
            .set("spark.hadoop.fs.s3a.secret.key", storage.secretKey())
            .set(
                "spark.hadoop.fs.s3a.aws.credentials.provider",
                "org.apache.hadoop.fs.s3a.SimpleAWSCredentialsProvider")
            // Buffers uploads in memory. Buffering on disk goes through Hadoop's native file
            // access, which is not there on Windows.
            .set("spark.hadoop.fs.s3a.fast.upload.buffer", "bytebuffer");
    storage
        .endpoint()
        .ifPresent(endpoint ->
            conf.set("spark.hadoop.fs.s3a.endpoint", endpoint)
                // Storage other than Amazon S3 is addressed as host/bucket, not bucket.host.
                .set("spark.hadoop.fs.s3a.path.style.access", "true")
                // Encrypted unless the endpoint says http in so many words. One written
                // without a scheme, such as storage.example:443, gets its scheme from this
                // setting, and must not end up unencrypted by accident.
                .set(
                    "spark.hadoop.fs.s3a.connection.ssl.enabled",
                    String.valueOf(!endpoint.toLowerCase(Locale.ROOT).startsWith("http:"))));
    return conf;
  }

  @Override
  public BeamSession open(
      SimulationConfig config, SummaryOptions options, int partitions, Optional<String> snapshot) {
    SparkRunnerOptions runnerOptions = new SparkRunnerOptions(partitions);
    SparkBeamRunner runner =
        snapshot
            .map(location ->
                new SparkBeamRunner(context, config, options, runnerOptions, store.load(location)))
            .orElseGet(() -> new SparkBeamRunner(context, config, options, runnerOptions));
    return new SparkBeamSession(runner, store);
  }

  // Hadoop hands out one shared FileSystem per storage, which Spark uses too. Closing it would
  // break every later read and write, so it is deliberately left open.
  @SuppressWarnings("PMD.CloseResource")
  @Override
  public void deleteSnapshot(String location) {
    Path root = new Path(location);
    try {
      FileSystem files = root.getFileSystem(session.sparkContext().hadoopConfiguration());
      // Returns false when there is nothing at the location, which is fine.
      files.delete(root, true);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not remove the snapshot at " + location, e);
    }
  }

  /** Stops the Spark session. */
  @Override
  public void close() {
    session.stop();
  }
}
