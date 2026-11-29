package io.github.aleksamcode.collider.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.api.WebServer;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Uses a {@link RunningServer} the way the web interface will: only through HTTP. This is the one
 * place where the generated wiring, the generated routes, Spark, PostgreSQL and storage are all
 * exercised together. Needs Docker.
 */
@Timeout(600)
class ApiIntegrationTest {

  private static final String SIMULATIONS = "/api/simulations";
  private static final String STATUS = "status";
  private static final Duration PATIENCE = Duration.ofMinutes(4);
  private static final ObjectMapper JSON = WebServer.jsonMapper();

  private static RunningServer server;
  private static HttpClient client;

  @BeforeAll
  static void startServer() {
    server = RunningServer.shared();
    client = HttpClient.newHttpClient();
  }

  @AfterAll
  static void closeClient() {
    if (client != null) {
      client.close();
    }
  }

  private static HttpResponse<String> send(HttpRequest.Builder request)
      throws IOException, InterruptedException {
    return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static HttpRequest.Builder to(String path) {
    return HttpRequest.newBuilder(URI.create(server.address() + path));
  }

  private static HttpRequest.Builder posting(String path, String body) {
    return to(path)
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body));
  }

  private static JsonNode get(String path) throws IOException, InterruptedException {
    HttpResponse<String> response = send(to(path));
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return JSON.readTree(response.body());
  }

  /** Asks for the simulation until it has the given status, and returns it. */
  private static JsonNode awaitStatus(String id, String status)
      throws IOException, InterruptedException {
    long deadline = System.nanoTime() + PATIENCE.toNanos();
    while (true) {
      JsonNode simulation = get(SIMULATIONS + "/" + id);
      if (status.equals(simulation.get(STATUS).asText())) {
        return simulation;
      }
      assertThat(simulation.get(STATUS).asText()).as("%s", simulation).isNotEqualTo("FAILED");
      assertThat(System.nanoTime()).as("waited too long for %s", simulation).isLessThan(deadline);
      Thread.sleep(100);
    }
  }

  @Test
  void simulationIsCreatedRunAndRemovedOverHttp() throws IOException, InterruptedException {
    SimulationSpec spec =
        SimulationSpec.from(
            SimulationConfig.builder()
                .beamSize(1_000)
                .numberOfSeeds(200)
                .crossingsPerRun(10)
                .runs(2)
                .seed(2026)
                .build(),
            4);

    HttpResponse<String> created = send(posting(SIMULATIONS, JSON.writeValueAsString(spec)));

    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    String id = JSON.readTree(created.body()).get("id").asText();
    String simulation = SIMULATIONS + "/" + id;
    assertThat(awaitStatus(id, "FINISHED").get("completedRuns").asInt()).isEqualTo(2);
    assertThat(get(simulation + "/runs")).hasSize(2);
    assertThat(get(simulation + "/runs/2").get("sample")).hasSize(50);
    assertThat(get(simulation + "/snapshot").get("run").asInt()).isEqualTo(2);
    assertThat(get(SIMULATIONS)).extracting(listed -> listed.get("id").asText()).contains(id);

    HttpResponse<String> removed = send(to(simulation).DELETE());

    assertThat(removed.statusCode()).isEqualTo(204);
    assertThat(send(to(simulation)).statusCode()).isEqualTo(404);
  }

  @Test
  void invalidRequestIsRefusedByTheValidatorTheWiringProvides()
      throws IOException, InterruptedException {
    HttpResponse<String> refused =
        send(
            posting(
                SIMULATIONS + "/00000000-0000-0000-0000-000000000001/resume",
                "{\"targetRuns\": 0}"));

    assertThat(refused.statusCode()).as(refused.body()).isEqualTo(400);
    assertThat(JSON.readTree(refused.body()).get("problems").get(0).get("field").asText())
        .isEqualTo("targetRuns");
  }

  @Test
  void simulationCanBeFollowedLiveOverItsEventStream() throws IOException, InterruptedException {
    SimulationSpec spec =
        SimulationSpec.from(
            SimulationConfig.builder()
                .beamSize(1_000)
                .numberOfSeeds(200)
                .crossingsPerRun(10)
                .runs(3)
                .seed(2026)
                .build(),
            4);
    HttpResponse<String> created = send(posting(SIMULATIONS, JSON.writeValueAsString(spec)));
    String id = JSON.readTree(created.body()).get("id").asText();
    BlockingQueue<String> lines = new LinkedBlockingQueue<>();

    // Read as a browser reads it: the request stays open, and lines arrive as things happen.
    CompletableFuture<Void> stream =
        client
            .sendAsync(
                to(SIMULATIONS + "/" + id + "/events")
                    // What a browser sends when it opens an event stream.
                    .header("Accept", "text/event-stream")
                    .build(),
                HttpResponse.BodyHandlers.ofLines())
            .thenAccept(response -> response.body().forEach(lines::add));

    List<String> received = new ArrayList<>();
    while (received.stream().noneMatch(line -> line.contains("\"status\":\"FINISHED\""))) {
      String line = lines.poll(PATIENCE.toSeconds(), TimeUnit.SECONDS);
      assertThat(line).as("a line of the stream; so far: %s", received).isNotNull();
      received.add(line);
    }
    stream.cancel(true);
    assertThat(received).contains("event: simulation", "event: run");
    assertThat(received)
        .filteredOn(line -> line.startsWith("data:") && line.contains("\"particleCount\""))
        .extracting(line -> JSON.readTree(line.substring("data:".length())).get("run").asInt())
        .containsSubsequence(3)
        .isSorted();
  }

  @Test
  void descriptionOfTheApiIsServed() throws IOException, InterruptedException {
    assertThat(get("/openapi.json").get("paths").has(SIMULATIONS)).isTrue();
  }
}
