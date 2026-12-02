package io.github.aleksamcode.collider.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.api.CreateRequest;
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
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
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

  /** What a line of an event stream that carries the data of an event starts with. */
  private static final String DATA = "data:";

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

  /** Asks for the simulation at an address until it has the given status, and returns it. */
  private static JsonNode awaitStatus(String address, String status)
      throws IOException, InterruptedException {
    long deadline = System.nanoTime() + PATIENCE.toNanos();
    while (true) {
      JsonNode simulation = get(address);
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

    HttpResponse<String> created =
        send(posting(SIMULATIONS, JSON.writeValueAsString(new CreateRequest("Over HTTP", spec))));

    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    String id = JSON.readTree(created.body()).get("id").asText();
    String simulation = SIMULATIONS + "/" + id;
    assertThat(awaitStatus(simulation, "FINISHED").get("completedRuns").asInt()).isEqualTo(2);
    assertThat(get(simulation + "/runs")).hasSize(2);
    assertThat(get(simulation + "/runs/2").get("sample")).hasSize(50);
    assertThat(get(simulation + "/snapshot").get("run").asInt()).isEqualTo(2);
    assertThat(get(SIMULATIONS + "?size=100").get("items"))
        .extracting(listed -> listed.get("id").asText())
        .contains(id);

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
                // Far more than it can do before it is stopped just below.
                .runs(10_000)
                .seed(2026)
                .build(),
            4);
    HttpResponse<String> created =
        send(posting(SIMULATIONS, JSON.writeValueAsString(new CreateRequest("Over HTTP", spec))));
    String simulation = SIMULATIONS + "/" + JSON.readTree(created.body()).get("id").asText();
    // The simulation is stopped first and continued only once the stream is open. Listening to
    // one that is already running would be a race: the runs could be over before the stream is
    // there, and a stream does not repeat what happened before it was opened.
    send(posting(simulation + "/stop", ""));
    int done = awaitStatus(simulation, "STOPPED").get("completedRuns").asInt();
    BlockingQueue<String> lines = new LinkedBlockingQueue<>();

    // Read as a browser reads it: the request stays open, and lines arrive as things happen.
    // This returns as soon as the answer has begun, with the lines still to come.
    HttpResponse<Stream<String>> stream =
        client.send(
            to(simulation + "/events")
                // What a browser sends when it opens an event stream.
                .header("Accept", "text/event-stream")
                .build(),
            HttpResponse.BodyHandlers.ofLines());
    List<String> before;
    List<String> received;
    // Closing the lines closes the connection, which also ends the thread that reads them.
    try (Stream<String> incoming = stream.body()) {
      // The lines never end by themselves, so they are read on a thread of their own, and this
      // one only takes what has arrived.
      Thread reader = new Thread(() -> readInto(lines, incoming), "event-stream-reader");
      reader.setDaemon(true);
      reader.start();
      // The stream starts with the simulation as it is, which shows that it is open.
      before = linesUntilStatus(lines, "STOPPED");
      send(posting(simulation + "/resume", "{\"targetRuns\": " + (done + 2) + "}"));
      received = linesUntilStatus(lines, "FINISHED");
    }

    assertThat(stream.statusCode()).isEqualTo(200);
    assertThat(before).contains("event: simulation").doesNotContain("event: run");
    assertThat(received).contains("event: simulation", "event: run");
    assertThat(received)
        .filteredOn(line -> line.startsWith(DATA) && line.contains("\"meanEnergy\""))
        .extracting(line -> JSON.readTree(line.substring(DATA.length())).get("run").asInt())
        .containsExactly(done + 1, done + 2);
    // The beam is saved before the simulation is said to have finished, and that is told too:
    // when, and after which run, but not where.
    assertThat(received).contains("event: snapshot");
    assertThat(received)
        .filteredOn(line -> line.startsWith(DATA) && line.contains("\"savedAt\""))
        .last()
        .satisfies(line -> {
          assertThat(JSON.readTree(line.substring(DATA.length())).get("run").asInt())
              .isEqualTo(done + 2);
          assertThat(line).doesNotContain("location", "s3a:");
        });
  }

  // Reading ends with an exception when the connection is closed, which is how it is stopped.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private static void readInto(BlockingQueue<String> lines, Stream<String> incoming) {
    try {
      incoming.forEach(lines::add);
    } catch (RuntimeException ignored) {
      // The test closed the stream.
    }
  }

  /** Takes lines of a stream until one carries a simulation in the given status. */
  private static List<String> linesUntilStatus(BlockingQueue<String> lines, String status)
      throws InterruptedException {
    List<String> received = new ArrayList<>();
    String marker = "\"status\":\"" + status + "\"";
    while (received.stream().noneMatch(line -> line.contains(marker))) {
      String line = lines.poll(PATIENCE.toSeconds(), TimeUnit.SECONDS);
      assertThat(line).as("a line of the stream; so far: %s", received).isNotNull();
      received.add(line);
    }
    return received;
  }

  @Test
  void descriptionOfTheApiIsServed() throws IOException, InterruptedException {
    assertThat(get("/openapi.json").get("paths").has(SIMULATIONS)).isTrue();
  }
}
