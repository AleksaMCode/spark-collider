package io.github.aleksamcode.collider.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.avaje.inject.BeanScope;
import io.github.aleksamcode.collider.server.api.WebServer;
import io.github.aleksamcode.collider.server.config.DatabaseSettings;
import io.github.aleksamcode.collider.server.config.HttpSettings;
import io.github.aleksamcode.collider.server.config.ServerConfig;
import io.github.aleksamcode.collider.server.config.SimulationSettings;
import io.github.aleksamcode.collider.server.config.SparkSettings;
import io.github.aleksamcode.collider.server.config.StorageSettings;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.util.Optional;
import java.util.UUID;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * The whole server as it is wired together for real, for integration tests: the web server, the
 * service and its worker threads, Spark local to the test JVM, a PostgreSQL container and a Silo
 * container for the snapshots. Needs Docker.
 *
 * <p>There is one for all the integration tests of a run, started when the first test asks for it
 * and stopped when the test JVM ends. A JVM cannot usefully hold two in a row: Hadoop keeps its
 * connection to the first one's storage and would hand it to the second.
 */
final class RunningServer {

  static final String BUCKET = "beams";

  private static final String DATABASE_NAME = "collider";
  private static final String USER = "collider-test";
  private static final String PASSWORD = "collider-test-secret";
  private static final int DATABASE_PORT = 5432;
  private static final String ACCESS_KEY = "collider-test";
  private static final String SECRET_KEY = "collider-test-secret";
  private static final int S3_PORT = 9000;
  private static final String BIND_ADDRESS = "spark.driver.bindAddress";
  private static final String DRIVER_HOST = "spark.driver.host";

  private final GenericContainer<?> postgres;
  private final GenericContainer<?> silo;
  private final BeanScope beans;

  /** The server shared by all integration tests, started on first use. */
  static RunningServer shared() {
    return Shared.SERVER;
  }

  /** Holds the shared server. The JVM creates it once, when it is first asked for. */
  private static final class Shared {

    static final RunningServer SERVER = start();

    private static RunningServer start() {
      try {
        RunningServer started = new RunningServer();
        Runtime.getRuntime().addShutdownHook(new Thread(started::stop, "stop-test-server"));
        return started;
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Interrupted while starting the test server", e);
      }
    }
  }

  /** Starts the containers and then the server. */
  private RunningServer() throws IOException, InterruptedException {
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
            // Any free port, so the test does not clash with a server that is running.
            new HttpSettings(loopback, 0),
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
            new SimulationSettings(1, 2, 50));
    // Everything else is created by the server's own wiring.
    beans = BeanScope.builder().bean(ServerConfig.class, config).build();
  }

  SimulationService service() {
    return beans.get(SimulationService.class);
  }

  /** The address the API is served from. */
  String address() {
    return "http://"
        + InetAddress.getLoopbackAddress().getHostAddress()
        + ":"
        + beans.get(WebServer.class).port();
  }

  /** Lists the files kept in storage for a simulation, one per line; blank if there are none. */
  String filesOf(UUID id) throws IOException, InterruptedException {
    return storageClient("ls --recursive local/" + BUCKET + "/simulations/" + id + "/");
  }

  /** Runs the client that ships inside the Silo image, and returns what it printed. */
  private String storageClient(String command) throws IOException, InterruptedException {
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

  /** Stops the server and then the containers. */
  private void stop() {
    beans.close();
    System.clearProperty(BIND_ADDRESS);
    System.clearProperty(DRIVER_HOST);
    silo.stop();
    postgres.stop();
  }
}
