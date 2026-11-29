package io.github.aleksamcode.collider.spark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.aleksamcode.collider.engine.BeamSource;
import io.github.aleksamcode.collider.engine.Particle;
import io.github.aleksamcode.collider.engine.Rng;
import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.engine.SummaryOptions;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.hadoop.fs.FileSystem;
import org.apache.hadoop.fs.Path;
import org.apache.spark.SparkConf;
import org.apache.spark.api.java.JavaRDD;
import org.apache.spark.api.java.JavaSparkContext;
import org.apache.spark.sql.SaveMode;
import org.apache.spark.sql.SparkSession;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * Saves and loads beams against real S3-compatible storage: a Silo container that exists only for
 * the duration of these tests. Needs Docker.
 */
@Tag("integration")
class ParquetBeamStoreIntegrationTest {

  private static final String ACCESS_KEY = "collider-test";
  private static final String SECRET_KEY = "collider-test-secret";
  private static final String BUCKET = "beams";
  private static final int S3_PORT = 9000;
  private static final SparkRunnerOptions FOUR_PARTITIONS = new SparkRunnerOptions(4);

  private static GenericContainer<?> silo;
  private static JavaSparkContext spark;
  private static SparkSession session;
  private static ParquetBeamStore store;

  @BeforeAll
  static void startStorageAndSpark() throws IOException, InterruptedException {
    silo =
        new GenericContainer<>(DockerImageName.parse(System.getProperty("collider.silo.image")))
            .withEnv("MINIO_ROOT_USER", ACCESS_KEY)
            .withEnv("MINIO_ROOT_PASSWORD", SECRET_KEY)
            .withCommand("server", "/data")
            .withExposedPorts(S3_PORT)
            // The ready probe, not the liveness one: the bucket is created straight after
            // start-up, so the S3 API has to be accepting requests, not just the process running.
            .waitingFor(Wait.forHttp("/minio/health/ready").forPort(S3_PORT));
    silo.start();
    createBucket();

    String loopback = InetAddress.getLoopbackAddress().getHostAddress();
    String endpoint = "http://" + silo.getHost() + ":" + silo.getMappedPort(S3_PORT);
    SparkConf conf =
        new SparkConf()
            .setMaster("local[2]")
            .setAppName("spark-collider-integration-tests")
            .set("spark.ui.enabled", "false")
            .set("spark.driver.bindAddress", loopback)
            .set("spark.driver.host", loopback)
            .set("spark.hadoop.fs.s3a.endpoint", endpoint)
            .set("spark.hadoop.fs.s3a.endpoint.region", "us-east-1")
            .set("spark.hadoop.fs.s3a.access.key", ACCESS_KEY)
            .set("spark.hadoop.fs.s3a.secret.key", SECRET_KEY)
            .set("spark.hadoop.fs.s3a.path.style.access", "true")
            .set("spark.hadoop.fs.s3a.connection.ssl.enabled", "false")
            .set(
                "spark.hadoop.fs.s3a.aws.credentials.provider",
                "org.apache.hadoop.fs.s3a.SimpleAWSCredentialsProvider")
            // Buffers uploads in memory, so nothing is written to the local disk on the way.
            .set("spark.hadoop.fs.s3a.fast.upload.buffer", "bytebuffer");
    spark = new JavaSparkContext(conf);
    session = SparkSession.builder().sparkContext(spark.sc()).getOrCreate();
    store = new ParquetBeamStore(session);
  }

  /** Creates the bucket with the client that ships inside the Silo image. */
  private static void createBucket() throws IOException, InterruptedException {
    Container.ExecResult result =
        silo.execInContainer(
            "sh",
            "-c",
            "MC_HOST_local=http://"
                + ACCESS_KEY
                + ":"
                + SECRET_KEY
                + "@127.0.0.1:"
                + S3_PORT
                + " mcli mb local/"
                + BUCKET);
    assertThat(result.getExitCode()).as(result.getStderr()).isZero();
  }

  @AfterAll
  static void stopSparkAndStorage() {
    if (spark != null) {
      spark.close();
    }
    if (silo != null) {
      silo.stop();
    }
  }

  private static String location(String name) {
    return "s3a://" + BUCKET + "/" + name;
  }

  private static SimulationConfig config() {
    return SimulationConfig.builder()
        .beamSize(1_001)
        .numberOfSeeds(200)
        .crossingsPerRun(10)
        .seed(2026)
        .build();
  }

  private static SparkBeamRunner runner() {
    return new SparkBeamRunner(spark, config(), SummaryOptions.defaults(), FOUR_PARTITIONS);
  }

  @Test
  void loadedBeamIsExactlyTheSavedBeam() {
    try (SparkBeamRunner runner = runner()) {
      runner.run(2);

      store.save(runner, location("round-trip"));
      JavaRDD<Particle> loaded = store.load(location("round-trip")).beam();

      assertThat(loaded.getNumPartitions()).isEqualTo(runner.beam().getNumPartitions());
      assertThat(loaded.glom().collect()).isEqualTo(runner.beam().glom().collect());
    }
  }

  @Test
  void simulationContinuesFromSnapshotAsIfUninterrupted() {
    List<RunSummary> expected;
    try (SparkBeamRunner uninterrupted = runner()) {
      expected = uninterrupted.run(4).subList(2, 4);
    }
    try (SparkBeamRunner firstHalf = runner()) {
      firstHalf.run(2);
      store.save(firstHalf, location("resume"));
    }

    try (SparkBeamRunner resumed =
        new SparkBeamRunner(
            spark,
            config(),
            SummaryOptions.defaults(),
            FOUR_PARTITIONS,
            store.load(location("resume")))) {
      // The snapshot brought the run count with it: nothing was passed in by hand.
      assertThat(resumed.completedRuns()).isEqualTo(2);
      assertThat(resumed.beamSize()).isEqualTo(1_001);
      assertThat(resumed.run(2)).isEqualTo(expected);
    }
  }

  @Test
  void injectedSimulationContinuesFromSnapshotAsIfUninterrupted() {
    // 200 particles fill two of the four partitions asked for; injecting 200 more must not
    // change the layout the continued simulation collides in.
    SimulationConfig small =
        SimulationConfig.builder().beamSize(200).numberOfSeeds(50).seed(2026).build();
    List<Particle> injected = new BeamSource.Fixed(1.0, 0.5).create(200, Rng.create(1));
    RunSummary expected;
    try (SparkBeamRunner uninterrupted =
        new SparkBeamRunner(spark, small, SummaryOptions.defaults(), FOUR_PARTITIONS)) {
      uninterrupted.runOnce();
      uninterrupted.inject(injected);
      expected = uninterrupted.runOnce();
    }
    try (SparkBeamRunner firstPart =
        new SparkBeamRunner(spark, small, SummaryOptions.defaults(), FOUR_PARTITIONS)) {
      firstPart.runOnce();
      firstPart.inject(injected);
      store.save(firstPart, location("injected-resume"));
    }

    try (SparkBeamRunner resumed =
        new SparkBeamRunner(
            spark,
            small,
            SummaryOptions.defaults(),
            FOUR_PARTITIONS,
            store.load(location("injected-resume")))) {
      assertThat(resumed.runOnce()).isEqualTo(expected);
    }
  }

  @Test
  void snapshotKeepsInjectedParticlesInPlace() {
    try (SparkBeamRunner runner = runner()) {
      runner.runOnce();
      runner.inject(new BeamSource.Fixed(1.0, 0.5).create(99, Rng.create(1)));

      store.save(runner, location("injected"));
      JavaRDD<Particle> loaded = store.load(location("injected")).beam();

      assertThat(loaded.count()).isEqualTo(1_100);
      assertThat(loaded.glom().collect()).isEqualTo(runner.beam().glom().collect());
    }
  }

  @Test
  void snapshotRecordsTheNumberOfCompletedRuns() {
    String counted = location("runs");
    try (SparkBeamRunner runner = runner()) {
      store.save(runner, counted);
      assertThat(store.load(counted).completedRuns()).isZero();

      runner.run(3);
      store.save(runner, counted);
      assertThat(store.load(counted).completedRuns()).isEqualTo(3);
    }
    assertThatIllegalArgumentException()
        .isThrownBy(() -> store.save(spark.parallelize(List.of(Particle.of(1.0, 0.1))), -1, "x"))
        .withMessageContaining("completedRuns");
  }

  @Test
  void savingAgainReplacesTheSnapshot() {
    JavaRDD<Particle> first = spark.parallelize(List.of(Particle.of(1.0, 0.1)), 1);
    JavaRDD<Particle> second =
        spark.parallelize(List.of(Particle.of(2.0, 0.2), Particle.of(3.0, 0.3)), 1);

    store.save(first, 0, location("replaced"));
    store.save(second, 0, location("replaced"));

    assertThat(store.load(location("replaced")).beam().collect())
        .containsExactly(Particle.of(2.0, 0.2), Particle.of(3.0, 0.3));
  }

  @Test
  void loadedBeamCanBeSavedBackToItsOwnLocation() {
    List<Particle> particles =
        List.of(Particle.of(1.0, 0.1), Particle.of(2.0, 0.2), Particle.of(3.0, 0.3));
    String inPlace = location("in-place");
    store.save(spark.parallelize(particles, 2), 0, inPlace);

    // The beam being saved is still read from the files this save replaces.
    store.save(store.load(inPlace).beam(), 0, inPlace);

    assertThat(store.load(inPlace).beam().collect()).isEqualTo(particles);
  }

  @Test
  void failedSaveKeepsThePreviousSnapshot() throws IOException {
    List<Particle> particles = List.of(Particle.of(1.0, 0.1), Particle.of(2.0, 0.2));
    String kept = location("kept");
    store.save(spark.parallelize(particles, 1), 0, kept);
    JavaRDD<Particle> failing =
        spark
            .parallelize(List.of(Particle.of(9.0, 0.9)), 1)
            .map(particle -> {
              throw new IllegalStateException("task failed on purpose");
            });

    assertThatThrownBy(() -> store.save(failing, 0, kept))
        .hasStackTraceContaining("task failed on purpose");
    assertThat(entriesAt(kept)).containsExactlyInAnyOrder("_snapshot-1", "data-1");

    assertThat(store.load(kept).beam().collect()).isEqualTo(particles);
    // Nothing is left behind from the failed attempt, so the next save starts clean.
    store.save(spark.parallelize(List.of(Particle.of(5.0, 0.5)), 1), 0, kept);
    assertThat(store.load(kept).beam().collect()).containsExactly(Particle.of(5.0, 0.5));
  }

  @Test
  void emptyPartitionsAreRestored() {
    Particle first = Particle.of(1.0, 0.1);
    Particle second = Particle.of(2.0, 0.2);
    JavaRDD<Particle> empty = spark.parallelize(List.<Particle>of(), 1);
    // Partitions: none, [first], none, [second], none.
    JavaRDD<Particle> beam =
        empty
            .union(spark.parallelize(List.of(first), 1))
            .union(empty)
            .union(spark.parallelize(List.of(second), 1))
            .union(empty);

    store.save(beam, 0, location("gaps"));
    JavaRDD<Particle> loaded = store.load(location("gaps")).beam();

    assertThat(loaded.getNumPartitions()).isEqualTo(5);
    assertThat(loaded.glom().collect())
        .containsExactly(List.of(), List.of(first), List.of(), List.of(second), List.of());
  }

  @Test
  void locationWithoutSnapshotIsRejected() {
    String unrelated = location("unrelated");
    // Parquet files, but not saved by the store, so there is no manifest.
    session.range(3).write().mode(SaveMode.Overwrite).parquet(unrelated);

    assertThatIllegalArgumentException()
        .isThrownBy(() -> store.load(unrelated))
        .withMessageContaining("There is no beam snapshot");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> store.load(location("never-written")))
        .withMessageContaining("There is no beam snapshot");
  }

  @Test
  void snapshotWithOnlyDamagedManifestIsNotLoaded() throws IOException {
    String damaged = location("damaged");
    store.save(spark.parallelize(List.of(Particle.of(1.0, 0.1)), 1), 0, damaged);

    writeFile(damaged + "/_snapshot-1", "version=not-a-number\ncomplete=true\n");

    assertThatIllegalArgumentException()
        .isThrownBy(() -> store.load(damaged))
        .withMessageContaining("There is no beam snapshot");
  }

  @Test
  void emptyNewerManifestIsPassedOver() throws IOException {
    List<Particle> particles = List.of(Particle.of(1.0, 0.1), Particle.of(2.0, 0.2));
    String truncated = location("truncated");
    store.save(spark.parallelize(particles, 1), 7, truncated);
    // What a file system shows of a manifest whose writing was cut short at the very start.
    writeFile(truncated + "/_snapshot-2", "");

    BeamSnapshot loaded = store.load(truncated);

    assertThat(loaded.beam().collect()).isEqualTo(particles);
    assertThat(loaded.completedRuns()).isEqualTo(7);
  }

  @Test
  void partlyWrittenNewerManifestIsPassedOver() throws IOException {
    List<Particle> particles = List.of(Particle.of(1.0, 0.1), Particle.of(2.0, 0.2));
    String partial = location("partial");
    store.save(spark.parallelize(particles, 1), 7, partial);
    // Cut short in the middle of a number: without the closing line, the 1 that is left of a
    // larger partition count must not be believed.
    writeFile(partial + "/_snapshot-2", "version=2\npartitions=1");
    writeFile(partial + "/_snapshot-3", "version=3\npartitions=4\ncompletedRuns=9\ncomplete=tr");
    writeFile(partial + "/_snapshot-notes", "not a manifest at all");

    BeamSnapshot loaded = store.load(partial);

    assertThat(loaded.beam().collect()).isEqualTo(particles);
    assertThat(loaded.completedRuns()).isEqualTo(7);
  }

  @Test
  void savingRepeatedlyKeepsOnlyTheLatestParticles() throws IOException {
    String repeated = location("repeated");

    for (int round = 1; round <= 3; round++) {
      store.save(spark.parallelize(List.of(Particle.of(round, 0.5)), 1), 0, repeated);
    }

    assertThat(store.load(repeated).beam().collect()).containsExactly(Particle.of(3.0, 0.5));
    assertThat(entriesAt(repeated)).containsExactlyInAnyOrder("_snapshot-3", "data-3");
  }

  @Test
  void leftoverOfInterruptedSaveIsIgnoredAndLaterRemoved() throws IOException {
    List<Particle> particles = List.of(Particle.of(1.0, 0.1), Particle.of(2.0, 0.2));
    String interrupted = location("interrupted");
    store.save(spark.parallelize(particles, 1), 0, interrupted);
    // What a save leaves behind if it stops after writing particles but before the manifest.
    writeFile(interrupted + "/data-2/part-00000.parquet", "not a complete file");
    writeFile(interrupted + "/_snapshot-2", "version=2\npartitions=1\n");

    assertThat(store.load(interrupted).beam().collect()).isEqualTo(particles);

    store.save(spark.parallelize(List.of(Particle.of(5.0, 0.5)), 1), 0, interrupted);
    assertThat(store.load(interrupted).beam().collect()).containsExactly(Particle.of(5.0, 0.5));
    assertThat(entriesAt(interrupted)).containsExactlyInAnyOrder("_snapshot-2", "data-2");
  }

  /** The names of the files and folders directly inside a location. */
  // The FileSystem is shared with Spark, so it must not be closed here.
  @SuppressWarnings("PMD.CloseResource")
  private static List<String> entriesAt(String location) throws IOException {
    Path path = new Path(location);
    FileSystem files = path.getFileSystem(spark.hadoopConfiguration());
    return List.of(files.listStatus(path)).stream()
        .map(entry -> entry.getPath().getName())
        .toList();
  }

  private static void writeFile(String file, String content) throws IOException {
    Path path = new Path(file);
    FileSystem files = path.getFileSystem(spark.hadoopConfiguration());
    try (var out = files.create(path, true)) {
      out.write(content.getBytes(StandardCharsets.UTF_8));
    }
  }

  @Test
  void extremeValuesSurviveTheRoundTrip() {
    List<Particle> particles =
        List.of(
            Particle.of(0.0, 0.0),
            Particle.of(Double.MIN_VALUE, Math.nextDown(1.0)),
            Particle.of(Double.MAX_VALUE, 1.0),
            Particle.of(1.0 / 3.0, 2.0 / 3.0));

    store.save(spark.parallelize(particles, 2), 0, location("extremes"));

    assertThat(store.load(location("extremes")).beam().collect()).isEqualTo(particles);
  }

  @Test
  void emptySnapshotIsRejected() {
    store.save(spark.parallelize(List.<Particle>of(), 1), 0, location("empty"));

    assertThatIllegalArgumentException()
        .isThrownBy(() -> store.load(location("empty")))
        .withMessageContaining("holds no particles");
  }
}
