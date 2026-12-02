package io.github.aleksamcode.collider.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.engine.SummaryOptions;
import io.github.aleksamcode.collider.server.api.CreateRequest;
import io.github.aleksamcode.collider.server.api.WebServer;
import io.github.aleksamcode.collider.server.config.SparkSettings;
import io.github.aleksamcode.collider.server.config.StorageSettings;
import io.github.aleksamcode.collider.server.simulation.BeamSession;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec;
import io.github.aleksamcode.collider.server.spark.SparkBeamSessions;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Checks that a simulation gives the same results on a Spark cluster as on Spark inside one JVM.
 *
 * <p>The cluster is not started here. This is run against a server that is already running on one
 * ("make up-cluster", then "make cluster-check"), whose address is in {@code CLUSTER_API_URL}, and
 * is skipped without it: it is not part of the integration tests the pipeline runs. With the
 * address of the Spark master's page in {@code CLUSTER_SPARK_URL}, it also checks that the server
 * really has executors on workers, and is not running Spark inside itself after all.
 *
 * <p>The same settings are run here on Spark inside this JVM, and what every run reported is
 * compared with what the server gives for it, value for value.
 */
@EnabledIfEnvironmentVariable(named = "CLUSTER_API_URL", matches = ".+")
@Timeout(900)
class ClusterComparisonIntegrationTest {

  private static final ObjectMapper JSON = WebServer.jsonMapper();
  private static final Duration PATIENCE = Duration.ofMinutes(5);
  private static final String SIMULATIONS = "/api/simulations";
  private static final String COMPLETED_RUNS = "completedRuns";
  private static final String STATUS = "status";
  private static final int PARTITIONS = 8;

  /** More particles than any server keeps of a run as a sample, so the sample says how many. */
  private static final int BEAM_SIZE = 20_000;

  private static final HttpClient CLIENT = HttpClient.newHttpClient();

  /** Spark inside this JVM, on two threads. The storage is not used: nothing is saved here. */
  private static final SparkBeamSessions LOCAL =
      SparkBeamSessions.start(
          new SparkSettings("local[2]"),
          new StorageSettings("unused", Optional.empty(), "us-east-1", "unused", "unused"));

  @AfterAll
  static void closeClient() {
    CLIENT.close();
  }

  private static String api() {
    return System.getenv("CLUSTER_API_URL").replaceAll("/+$", "");
  }

  private static SimulationConfig config(int runs) {
    return SimulationConfig.builder()
        .beamSize(BEAM_SIZE)
        .numberOfSeeds(4_000)
        .crossingsPerRun(20)
        .runs(runs)
        .seed(2026)
        .build();
  }

  private static JsonNode send(HttpRequest.Builder request, int expected)
      throws IOException, InterruptedException {
    HttpResponse<String> answer =
        CLIENT.send(
            request.header("Content-Type", "application/json").build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(answer.statusCode()).as(answer.body()).isEqualTo(expected);
    return answer.body().isEmpty() ? JSON.nullNode() : JSON.readTree(answer.body());
  }

  private static HttpRequest.Builder to(String path) {
    return HttpRequest.newBuilder(URI.create(api() + path));
  }

  private static JsonNode get(String path) throws IOException, InterruptedException {
    return send(to(path).GET(), 200);
  }

  private static JsonNode post(String path, String body) throws IOException, InterruptedException {
    return send(
        to(path).POST(HttpRequest.BodyPublishers.ofString(body)),
        SIMULATIONS.equals(path) ? 201 : 200);
  }

  private static String create(int runs, String name) throws IOException, InterruptedException {
    CreateRequest request = new CreateRequest(name, SimulationSpec.from(config(runs), PARTITIONS));
    return post(SIMULATIONS, JSON.writeValueAsString(request)).get("id").asText();
  }

  /** Waits until the simulation is in the given status, and gives it as it is then. */
  private static JsonNode await(String id, String status) throws IOException, InterruptedException {
    return await(id, simulation -> status.equals(simulation.get(STATUS).asText()));
  }

  /**
   * Waits until the simulation is as asked, and gives it as it is then. Not for ever, and not for a
   * simulation that failed, which says why.
   */
  private static JsonNode await(String id, Predicate<JsonNode> asAsked)
      throws IOException, InterruptedException {
    long deadline = System.nanoTime() + PATIENCE.toNanos();
    while (true) {
      JsonNode simulation = get(SIMULATIONS + "/" + id);
      if (asAsked.test(simulation)) {
        return simulation;
      }
      assertThat(simulation.get(STATUS).asText())
          .as("the simulation failed: %s", simulation.path("error"))
          .isNotEqualTo("FAILED");
      assertThat(System.nanoTime()).as("waited too long for %s", simulation).isLessThan(deadline);
      Thread.sleep(250);
    }
  }

  /**
   * What the first runs of the simulation report on Spark inside this JVM, as the API writes it.
   */
  private static List<JsonNode> locally(int runs, int sampleSize) {
    SummaryOptions defaults = SummaryOptions.defaults();
    SummaryOptions options =
        new SummaryOptions(sampleSize, defaults.exampleCollisions(), defaults.histogramBins());
    List<JsonNode> reported = new ArrayList<>();
    try (BeamSession session = LOCAL.open(config(runs), options, PARTITIONS, Optional.empty())) {
      for (int run = 0; run < runs; run++) {
        reported.add(JSON.valueToTree(session.runOnce()));
      }
    }
    return reported;
  }

  /** Compares every run the server has of a simulation with the same run done here. */
  private static void assertSameAsLocally(String id, int runs)
      throws IOException, InterruptedException {
    String one = SIMULATIONS + "/" + id;
    int sampleSize = get(one + "/runs/1").get("sample").size();
    assertThat(sampleSize).as("the sample is a part of the beam").isLessThan(BEAM_SIZE);
    List<JsonNode> expected = locally(runs, sampleSize);
    assertThat(get(one + "/runs")).hasSize(runs);
    for (int run = 1; run <= runs; run++) {
      // As text: the same numbers are read back as other kinds of number, which are not equal.
      assertThat(get(one + "/runs/" + run))
          .as("run %s on the cluster, and on Spark inside one JVM", run)
          .hasToString(expected.get(run - 1).toString());
    }
  }

  @Test
  void serverRunsItsSimulationsOnWorkersOfTheCluster() throws IOException, InterruptedException {
    Optional<String> where =
        Optional.ofNullable(System.getenv("CLUSTER_SPARK_URL")).filter(url -> !url.isBlank());
    org.junit.jupiter.api.Assumptions.assumeTrue(
        where.isPresent(), "CLUSTER_SPARK_URL says where the Spark master is");
    String spark = where.orElseThrow();

    HttpResponse<String> answer =
        CLIENT.send(
            HttpRequest.newBuilder(URI.create(spark.replaceAll("/+$", "") + "/json/")).build(),
            HttpResponse.BodyHandlers.ofString());
    JsonNode master = JSON.readTree(answer.body());

    // The master goes on listing a worker that is gone for a while, as dead: one that was
    // stopped, or made again. Those do not count, and are nothing wrong.
    assertThat(master.get("workers"))
        .as("the workers of the cluster that are alive, among %s", master.get("workers"))
        .anySatisfy(worker -> assertThat(worker.get("state").asText()).isEqualTo("ALIVE"));
    assertThat(master.get("activeapps"))
        .as("what runs on the cluster")
        .singleElement()
        .satisfies(application -> {
          assertThat(application.get("name").asText()).isEqualTo("spark-collider");
          assertThat(application.get("cores").asInt()).as("the cores it was given").isPositive();
        });
  }

  @Test
  void simulationGivesTheSameResultsOnTheClusterAsOnSparkInsideOneJvm()
      throws IOException, InterruptedException {
    int runs = 6;
    String id = create(runs, "Cluster check");
    try {
      assertThat(await(id, "FINISHED").get(COMPLETED_RUNS).asInt()).isEqualTo(runs);

      assertSameAsLocally(id, runs);
    } finally {
      send(to(SIMULATIONS + "/" + id).DELETE(), 204);
    }
  }

  @Test
  void simulationContinuedFromSnapshotOnTheClusterGivesTheSameResultsToo()
      throws IOException, InterruptedException {
    // Far more runs than it gets to before it is stopped.
    String id = create(10_000, "Cluster check, continued");
    String one = SIMULATIONS + "/" + id;
    try {
      // Stopped once it has done a few runs: its beam is saved by the executors, to the storage.
      await(id, simulation -> simulation.get(COMPLETED_RUNS).asInt() >= 3);
      post(one + "/stop", "");
      int stoppedAt = await(id, "STOPPED").get(COMPLETED_RUNS).asInt();
      assertThat(get(one + "/snapshot").get("run").asInt()).isEqualTo(stoppedAt);

      // Continued for a few runs more, from the beam the executors read back.
      int runs = stoppedAt + 3;
      post(one + "/resume", "{\"targetRuns\": " + runs + "}");
      assertThat(await(id, "FINISHED").get(COMPLETED_RUNS).asInt()).isEqualTo(runs);

      assertSameAsLocally(id, runs);
    } finally {
      send(to(one).DELETE(), 204);
    }
  }
}
