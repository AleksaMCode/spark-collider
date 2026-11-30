package io.github.aleksamcode.collider.server.spark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.engine.SummaryOptions;
import io.github.aleksamcode.collider.server.config.SparkSettings;
import io.github.aleksamcode.collider.server.config.StorageSettings;
import io.github.aleksamcode.collider.server.simulation.BeamSession;
import io.github.aleksamcode.collider.spark.SparkBeamRunner;
import io.github.aleksamcode.collider.spark.SparkRunnerOptions;
import java.net.InetAddress;
import java.util.List;
import java.util.Optional;
import org.apache.spark.SparkConf;
import org.apache.spark.api.java.JavaSparkContext;
import org.apache.spark.sql.SparkSession;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Runs beams on a Spark session local to the test JVM. Saving and loading snapshots needs storage,
 * so that is covered by the integration tests.
 */
class SparkBeamSessionsTest {

  private static final String SECRET = "storage-secret";
  private static final SparkSettings LOCAL = new SparkSettings("local[2]");
  private static final SummaryOptions OPTIONS = new SummaryOptions(50, 4, 10);
  private static final SimulationConfig CONFIG =
      SimulationConfig.builder().beamSize(1_000).numberOfSeeds(200).seed(11).build();

  private static SparkSession session;
  private static SparkBeamSessions sessions;

  @BeforeAll
  static void startSpark() {
    // Keeps Spark on the loopback interface, so tests do not depend on the machine's network.
    String loopback = InetAddress.getLoopbackAddress().getHostAddress();
    SparkConf conf =
        SparkBeamSessions.configuration(LOCAL, storage(Optional.empty()))
            .set("spark.driver.bindAddress", loopback)
            .set("spark.driver.host", loopback);
    session = SparkSession.builder().config(conf).getOrCreate();
    sessions = new SparkBeamSessions(session);
  }

  @AfterAll
  static void stopSpark() {
    if (sessions != null) {
      sessions.close();
    }
  }

  private static StorageSettings storage(Optional<String> endpoint) {
    return new StorageSettings("beams", endpoint, "eu-central-1", "access", SECRET);
  }

  @Test
  void newBeamRunsAsTheSparkRunnerDoes() {
    List<RunSummary> expected;
    try (SparkBeamRunner runner =
        new SparkBeamRunner(
            JavaSparkContext.fromSparkContext(session.sparkContext()),
            CONFIG,
            OPTIONS,
            new SparkRunnerOptions(4))) {
      expected = runner.run(2);
    }

    try (BeamSession beam = sessions.open(CONFIG, OPTIONS, 4, Optional.empty())) {
      assertThat(beam.completedRuns()).isZero();
      assertThat(beam.beamSize()).isEqualTo(1_000);

      assertThat(beam.runOnce()).isEqualTo(expected.get(0));
      assertThat(beam.runOnce()).isEqualTo(expected.get(1));

      assertThat(beam.completedRuns()).isEqualTo(2);
      assertThat(expected.getFirst().sample()).hasSize(50);
    }
  }

  @Test
  void numberOfPartitionsIsPartOfWhatDecidesTheResults() {
    RunSummary four;
    RunSummary two;
    try (BeamSession beam = sessions.open(CONFIG, OPTIONS, 4, Optional.empty())) {
      four = beam.runOnce();
    }
    try (BeamSession beam = sessions.open(CONFIG, OPTIONS, 2, Optional.empty())) {
      two = beam.runOnce();
    }

    assertThat(four).isNotEqualTo(two);
  }

  @Test
  void configurationSaysWhereSparkRunsAndHowToSignInToStorage() {
    SparkConf conf =
        SparkBeamSessions.configuration(
            new SparkSettings("spark://cluster:7077"), storage(Optional.empty()));

    assertThat(conf.get("spark.master")).isEqualTo("spark://cluster:7077");
    assertThat(conf.get("spark.app.name")).isEqualTo("spark-collider");
    assertThat(conf.get("spark.ui.enabled")).isEqualTo("false");
    assertThat(conf.get("spark.hadoop.fs.s3a.access.key")).isEqualTo("access");
    assertThat(conf.get("spark.hadoop.fs.s3a.secret.key")).isEqualTo(SECRET);
    assertThat(conf.get("spark.hadoop.fs.s3a.endpoint.region")).isEqualTo("eu-central-1");
    // Amazon S3 itself: no endpoint to set, and buckets are addressed the usual way.
    assertThat(conf.contains("spark.hadoop.fs.s3a.endpoint")).isFalse();
    assertThat(conf.contains("spark.hadoop.fs.s3a.path.style.access")).isFalse();
  }

  @Test
  void otherStorageIsAddressedByItsEndpoint() {
    SparkConf conf =
        SparkBeamSessions.configuration(LOCAL, storage(Optional.of("http://localhost:9000")));

    assertThat(conf.get("spark.hadoop.fs.s3a.endpoint")).isEqualTo("http://localhost:9000");
    assertThat(conf.get("spark.hadoop.fs.s3a.path.style.access")).isEqualTo("true");
  }

  @ParameterizedTest
  @CsvSource({
    "http://localhost:9000, false",
    "HTTP://storage.example, false",
    "https://storage.example, true",
    "HTTPS://storage.example, true",
    // Without a scheme the connection is encrypted, never plain by accident.
    "storage.example:443, true",
    "storage.example, true",
    "httpstorage.example:9000, true"
  })
  void connectionIsEncryptedUnlessTheEndpointSaysHttp(String endpoint, String encrypted) {
    SparkConf conf = SparkBeamSessions.configuration(LOCAL, storage(Optional.of(endpoint)));

    assertThat(conf.get("spark.hadoop.fs.s3a.connection.ssl.enabled")).isEqualTo(encrypted);
  }

  @Test
  void sessionMustBePresent() {
    assertThatNullPointerException().isThrownBy(() -> new SparkBeamSessions(null));
  }
}
