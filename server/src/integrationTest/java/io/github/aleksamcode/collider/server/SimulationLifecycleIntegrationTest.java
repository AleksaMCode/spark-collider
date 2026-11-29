package io.github.aleksamcode.collider.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.avaje.inject.BeanScope;
import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.config.DatabaseSettings;
import io.github.aleksamcode.collider.server.config.ServerConfig;
import io.github.aleksamcode.collider.server.config.SimulationSettings;
import io.github.aleksamcode.collider.server.config.SparkSettings;
import io.github.aleksamcode.collider.server.config.StorageSettings;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec;
import io.github.aleksamcode.collider.server.simulation.SimulationStatus;
import io.github.aleksamcode.collider.server.simulation.SnapshotRecord;
import java.io.IOException;
import java.net.InetAddress;
import java.time.Duration;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * Runs simulations through the whole server as it is wired together for real: the service, its
 * worker threads, Spark local to the test JVM, a PostgreSQL container and a Silo container for the
 * snapshots. The containers exist only for the duration of these tests. Needs Docker.
 */
@Timeout(600)
class SimulationLifecycleIntegrationTest {

  private static final String DATABASE_NAME = "collider";
  private static final String USER = "collider-test";
  private static final String PASSWORD = "collider-test-secret";
  private static final int DATABASE_PORT = 5432;
  private static final String ACCESS_KEY = "collider-test";
  private static final String SECRET_KEY = "collider-test-secret";
  private static final String BUCKET = "beams";
  private static final int S3_PORT = 9000;
  private static final String BIND_ADDRESS = "spark.driver.bindAddress";
  private static final String DRIVER_HOST = "spark.driver.host";
  private static final Duration PATIENCE = Duration.ofMinutes(4);

  private static GenericContainer<?> postgres;
  private static GenericContainer<?> silo;
  private static BeanScope server;
  private static SimulationService service;

  @BeforeAll
  static void startServer() throws IOException, InterruptedException {
    postgres =
        new GenericContainer<>(DockerImageName.parse(System.getProperty("collider.postgres.image")))
            .withEnv("POSTGRES_DB", DATABASE_NAME)
            .withEnv("POSTGRES_USER", USER)
            .withEnv("POSTGRES_PASSWORD", PASSWORD)
            .withExposedPorts(DATABASE_PORT)
            // PostgreSQL starts twice in a new container, and is only usable the second time.
            .waitingFor(
                Wait.forLogMessage(".*database system is ready to accept connections.*\\s", 2));
    silo =
        new GenericContainer<>(DockerImageName.parse(System.getProperty("collider.silo.image")))
            .withEnv("MINIO_ROOT_USER", ACCESS_KEY)
            .withEnv("MINIO_ROOT_PASSWORD", SECRET_KEY)
            .withCommand("server", "/data")
            .withExposedPorts(S3_PORT)
            .waitingFor(Wait.forHttp("/minio/health/ready").forPort(S3_PORT));
    postgres.start();
    silo.start();
    storageClient("mb local/" + BUCKET);

    // Keeps Spark on the loopback interface, so tests do not depend on the machine's network.
    // Spark reads its own settings from system properties as well.
    String loopback = InetAddress.getLoopbackAddress().getHostAddress();
    System.setProperty(BIND_ADDRESS, loopback);
    System.setProperty(DRIVER_HOST, loopback);

    ServerConfig config =
        new ServerConfig(
            new DatabaseSettings(
                "jdbc:postgresql://"
                    + postgres.getHost()
                    + ":"
                    + postgres.getMappedPort(DATABASE_PORT)
                    + "/"
                    + DATABASE_NAME,
                USER,
                PASSWORD),
            new StorageSettings(
                BUCKET,
                Optional.of("http://" + silo.getHost() + ":" + silo.getMappedPort(S3_PORT)),
                StorageSettings.DEFAULT_REGION,
                ACCESS_KEY,
                SECRET_KEY),
            new SparkSettings("local[2]"),
            // One simulation at a time, a snapshot every 2 runs, 50 particles per sample.
            new SimulationSettings(1, 2, 50, 4));
    // Everything else is created by the server's own wiring.
    server = BeanScope.builder().bean(ServerConfig.class, config).build();
    service = server.get(SimulationService.class);
  }

  @AfterAll
  static void stopServer() {
    if (server != null) {
      server.close();
    }
    System.clearProperty(BIND_ADDRESS);
    System.clearProperty(DRIVER_HOST);
    if (silo != null) {
      silo.stop();
    }
    if (postgres != null) {
      postgres.stop();
    }
  }

  /** Runs the client that ships inside the Silo image, and returns what it printed. */
  private static String storageClient(String command) throws IOException, InterruptedException {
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
                + " mcli "
                + command);
    assertThat(result.getExitCode()).as(result.getStderr()).isZero();
    return result.getStdout();
  }

  private static String filesOf(UUID id) throws IOException, InterruptedException {
    return storageClient("ls --recursive local/" + BUCKET + "/simulations/" + id + "/");
  }

  private static SimulationSpec spec(int runs) {
    return SimulationSpec.from(
        SimulationConfig.builder()
            .beamSize(1_000)
            .numberOfSeeds(200)
            .crossingsPerRun(10)
            .runs(runs)
            .seed(2026)
            .build());
  }

  /** Waits until the stored simulation is as asked, and returns it. */
  private static Simulation await(UUID id, Predicate<Simulation> condition)
      throws InterruptedException {
    long deadline = System.nanoTime() + PATIENCE.toNanos();
    while (true) {
      Simulation simulation = service.find(id).orElseThrow();
      if (condition.test(simulation)) {
        return simulation;
      }
      assertThat(simulation.status())
          .as("simulation failed: %s", simulation.error())
          .isNotEqualTo(SimulationStatus.FAILED);
      assertThat(System.nanoTime()).as("waited too long for %s", simulation).isLessThan(deadline);
      Thread.sleep(100);
    }
  }

  private static Simulation awaitStatus(UUID id, SimulationStatus status)
      throws InterruptedException {
    return await(id, simulation -> simulation.status() == status);
  }

  @Test
  void simulationRunsToItsEndWithSummariesAndSnapshot() throws IOException, InterruptedException {
    Simulation created = service.create(spec(3));

    Simulation finished = awaitStatus(created.id(), SimulationStatus.FINISHED);

    assertThat(finished.completedRuns()).isEqualTo(3);
    assertThat(service.summaries(created.id()))
        .extracting(RunSummary::run)
        .containsExactly(1, 2, 3);
    RunSummary first = service.summary(created.id(), 1).orElseThrow();
    assertThat(first.particleCount()).isEqualTo(1_000);
    assertThat(first.sample()).hasSize(50);
    Optional<SnapshotRecord> snapshot = service.latestSnapshot(created.id());
    assertThat(snapshot).map(SnapshotRecord::run).contains(3);
    assertThat(snapshot).map(SnapshotRecord::particleCount).contains(1_000L);
    assertThat(snapshot)
        .map(SnapshotRecord::location)
        .contains("s3a://" + BUCKET + "/simulations/" + created.id());
    assertThat(filesOf(created.id())).contains(".parquet");
  }

  @Test
  void continuedSimulationGivesTheResultsOfOneThatWasNeverInterrupted()
      throws InterruptedException {
    Simulation interrupted = service.create(spec(3));
    awaitStatus(interrupted.id(), SimulationStatus.FINISHED);

    // Continues from the snapshot in storage, in a new beam session.
    service.resume(interrupted.id(), OptionalInt.of(6));
    Simulation continued =
        await(
            interrupted.id(),
            simulation ->
                simulation.status() == SimulationStatus.FINISHED
                    && simulation.completedRuns() == 6);
    Simulation whole = service.create(spec(6));
    awaitStatus(whole.id(), SimulationStatus.FINISHED);

    assertThat(continued.targetRuns()).isEqualTo(6);
    assertThat(service.summaries(interrupted.id())).hasSize(6);
    assertThat(service.summaries(interrupted.id())).isEqualTo(service.summaries(whole.id()));
  }

  @Test
  void runningSimulationStopsAfterItsCurrentRunAndCanBeContinued() throws InterruptedException {
    Simulation created = service.create(spec(10_000));
    await(created.id(), simulation -> simulation.completedRuns() >= 1);

    service.stop(created.id());
    Simulation stopped = awaitStatus(created.id(), SimulationStatus.STOPPED);

    assertThat(stopped.completedRuns()).isBetween(1, 9_999);
    assertThat(service.latestSnapshot(created.id()))
        .map(SnapshotRecord::run)
        .contains(stopped.completedRuns());
    assertThat(service.summaries(created.id())).hasSize(stopped.completedRuns());

    int target = stopped.completedRuns() + 1;
    service.resume(created.id(), OptionalInt.of(target));
    Simulation finished =
        await(
            created.id(),
            simulation ->
                simulation.status() == SimulationStatus.FINISHED
                    && simulation.completedRuns() == target);
    assertThat(finished.targetRuns()).isEqualTo(target);
  }

  @Test
  void removingSimulationRemovesItsSnapshotFromStorage() throws IOException, InterruptedException {
    Simulation created = service.create(spec(2));
    awaitStatus(created.id(), SimulationStatus.FINISHED);
    assertThat(filesOf(created.id())).isNotBlank();

    assertThat(service.delete(created.id())).isTrue();

    assertThat(filesOf(created.id())).isBlank();
    assertThat(service.find(created.id())).isEmpty();
    assertThat(service.summaries(created.id())).isEmpty();
  }

  @Test
  void removingSimulationThatNeverRanNeedsNoSnapshot() {
    Simulation waiting = service.create(spec(10_000));
    Simulation queuedBehindIt = service.create(spec(2));
    service.stop(queuedBehindIt.id());
    service.stop(waiting.id());

    assertThat(service.delete(queuedBehindIt.id())).isTrue();
  }
}
