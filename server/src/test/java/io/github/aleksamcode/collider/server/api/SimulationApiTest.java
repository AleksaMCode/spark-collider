package io.github.aleksamcode.collider.server.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.config.HttpSettings;
import io.github.aleksamcode.collider.server.config.SimulationSettings;
import io.github.aleksamcode.collider.server.config.StorageSettings;
import io.github.aleksamcode.collider.server.simulation.InMemoryStore;
import io.github.aleksamcode.collider.server.simulation.LocalBeamSessions;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Calls the API over HTTP, as a browser would. The web server is real and listens on a free port;
 * behind it, simulations are kept in memory and run by the engine's single-threaded runner when the
 * test says so.
 */
class SimulationApiTest {

  private static final String SIMULATIONS = "/api/simulations";
  private static final String GET = "GET";
  private static final String POST = "POST";
  private static final String DELETE = "DELETE";
  private static final String STATUS = "status";
  private static final String MESSAGE = "message";
  private static final String EMPTY_OBJECT = "{}";
  private static final String COMPLETED_RUNS = "completedRuns";
  private static final String TARGET_RUNS = "targetRuns";
  private static final String DECAY = "decay";
  private static final String BEAM_SIZE = "beamSize";
  private static final String STOP = "/stop";
  private static final String RESUME = "/resume";
  private static final String LOOPBACK = InetAddress.getLoopbackAddress().getHostAddress();
  private static final int RUNS = 5;

  private static final ObjectMapper JSON = WebServer.jsonMapper();
  private static final SimulationSpec SPEC =
      SimulationSpec.from(
          SimulationConfig.builder().beamSize(200).numberOfSeeds(40).runs(RUNS).seed(7).build(), 4);

  private final InMemoryStore store = new InMemoryStore();
  private final LocalBeamSessions sessions = new LocalBeamSessions();
  private final Deque<Runnable> handedOver = new ArrayDeque<>();
  private final HttpClient client = HttpClient.newHttpClient();
  private WebServer server;

  /** An answer of the API: its status code and its body as JSON. */
  private record Answer(int status, JsonNode body) {}

  @BeforeEach
  void startServer() {
    SimulationService service =
        new SimulationService(
            store,
            store,
            store,
            sessions,
            // A snapshot every 2 runs, 50 particles per sample.
            new SimulationSettings(1, 2, 50),
            new StorageSettings("beams", Optional.empty(), "us-east-1", "key", "secret"),
            Clock.systemUTC(),
            handedOver::add);
    server =
        new WebServer(
            new HttpSettings(LOOPBACK, 0),
            List.of(
                new SimulationController$Route(
                    new SimulationController(service), new RequestValidator()),
                new ErrorController$Route(new ErrorController())));
    server.start();
  }

  @AfterEach
  void stopServer() {
    server.close();
    client.close();
  }

  private Answer send(String method, String path, String body)
      throws IOException, InterruptedException {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create(address() + path))
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body))
            .header("Content-Type", "application/json")
            .build();
    HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
    return new Answer(response.statusCode(), JSON.readTree(response.body()));
  }

  private String address() {
    return "http://" + LOOPBACK + ":" + server.port();
  }

  private Answer get(String path) throws IOException, InterruptedException {
    return send(GET, path, null);
  }

  private static ObjectNode validRequest() {
    return JSON.valueToTree(SPEC);
  }

  /** One of the objects inside a request, to change its values. */
  private static ObjectNode part(ObjectNode request, String name) {
    return (ObjectNode) request.get(name);
  }

  /** Creates a simulation and returns its id. */
  private String create() throws IOException, InterruptedException {
    Answer created = send(POST, SIMULATIONS, validRequest().toString());
    assertThat(created.status()).isEqualTo(201);
    return created.body().get("id").asText();
  }

  /** Creates a simulation, lets it run to its end and returns its id. */
  private String createAndRun() throws IOException, InterruptedException {
    String id = create();
    runHandedOver();
    return id;
  }

  private void runHandedOver() {
    while (!handedOver.isEmpty()) {
      handedOver.remove().run();
    }
  }

  private static String one(String id) {
    return SIMULATIONS + "/" + id;
  }

  private static List<String> problemFields(Answer answer) {
    List<String> fields = new ArrayList<>();
    answer.body().get("problems").forEach(problem -> fields.add(problem.get("field").asText()));
    return fields;
  }

  private static void assertError(Answer answer, int status) {
    assertThat(answer.status()).as("%s", answer.body()).isEqualTo(status);
    assertThat(answer.body().get(STATUS).asInt()).isEqualTo(status);
    assertThat(answer.body().get(MESSAGE).asText()).isNotBlank();
    assertThat(answer.body().has("problems")).isTrue();
  }

  @Test
  void createdSimulationWaitsInTheQueue() throws IOException, InterruptedException {
    Answer created = send(POST, SIMULATIONS, validRequest().toString());

    assertThat(created.status()).isEqualTo(201);
    JsonNode simulation = created.body();
    assertThat(UUID.fromString(simulation.get("id").asText())).isNotNull();
    assertThat(simulation.get(STATUS).asText()).isEqualTo("QUEUED");
    assertThat(simulation.get(COMPLETED_RUNS).asInt()).isZero();
    assertThat(simulation.get(TARGET_RUNS).asInt()).isEqualTo(RUNS);
    assertThat(simulation.get("spec")).hasToString(validRequest().toString());
    // Times are written as text, and a value that is absent is left out.
    assertThat(simulation.get("createdAt").asText())
        .matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:.]+Z");
    assertThat(simulation.has("error")).isFalse();
  }

  @Test
  void simulationCanBeFollowedToItsEnd() throws IOException, InterruptedException {
    String id = createAndRun();

    Answer found = get(one(id));

    assertThat(found.status()).isEqualTo(200);
    assertThat(found.body().get(STATUS).asText()).isEqualTo("FINISHED");
    assertThat(found.body().get(COMPLETED_RUNS).asInt()).isEqualTo(RUNS);
    assertThat(found.body().get("spec").get(DECAY).get("type").asText()).isEqualTo("MIXED");
  }

  @Test
  void simulationsAreListedNewestFirst() throws IOException, InterruptedException {
    assertThat(get(SIMULATIONS).body()).isEmpty();
    String first = create();
    Thread.sleep(5);
    String second = create();

    Answer listed = get(SIMULATIONS);

    assertThat(listed.body())
        .extracting(simulation -> simulation.get("id").asText())
        .containsExactly(second, first);
    assertThat(listed.status()).isEqualTo(200);
  }

  @Test
  void unknownSimulationIsNotFound() throws IOException, InterruptedException {
    String unknown = one(UUID.randomUUID().toString());

    assertError(get(unknown), 404);
    assertError(send(POST, unknown + STOP, null), 404);
    assertError(send(POST, unknown + RESUME, EMPTY_OBJECT), 404);
    assertError(send(DELETE, unknown, null), 404);
    assertError(get(unknown + "/runs"), 404);
    assertError(get(unknown + "/runs/1"), 404);
    assertError(get(unknown + "/snapshot"), 404);
  }

  @Test
  void addressThatIsNotWellFormedIsBadRequest() throws IOException, InterruptedException {
    String id = create();

    assertError(get(one("not-an-id")), 400);
    assertError(get(one(id) + "/runs/first"), 400);
  }

  @Test
  void everyValueOutsideItsRangeIsReportedAtOnce() throws IOException, InterruptedException {
    ObjectNode request = validRequest();
    request.put(BEAM_SIZE, 1);
    request.put("runs", 0);
    request.put("partitions", 0);
    part(request, "scaling").put("k1", 2.0);
    part(request, "source").put("maxCharge", 3.0);

    Answer answer = send(POST, SIMULATIONS, request.toString());

    assertError(answer, 400);
    assertThat(problemFields(answer))
        .as("%s", answer.body())
        .containsExactly(BEAM_SIZE, "partitions", "runs", "scaling.k1", "source.maxCharge");
    assertThat(answer.body().get("problems").get(0).get(MESSAGE).asText()).isNotBlank();
    assertThat(get(SIMULATIONS).body()).isEmpty();
  }

  @Test
  void rulesAcrossValuesAreCheckedToo() throws IOException, InterruptedException {
    ObjectNode moreSeedsThanParticles = validRequest();
    moreSeedsThanParticles.put("numberOfSeeds", 201);
    ObjectNode rateTooHigh = validRequest();
    part(rateTooHigh, DECAY).put("type", "FLUCTUATION").put("fluctuationRate", 1.5);

    Answer seeds = send(POST, SIMULATIONS, moreSeedsThanParticles.toString());
    Answer rate = send(POST, SIMULATIONS, rateTooHigh.toString());

    assertError(seeds, 400);
    assertThat(seeds.body().get(MESSAGE).asText()).contains("numberOfSeeds");
    assertError(rate, 400);
    assertThat(rate.body().get(MESSAGE).asText()).contains("fluctuationRate");
    assertThat(get(SIMULATIONS).body()).isEmpty();
  }

  @Test
  void partThatIsLeftOutIsNamed() throws IOException, InterruptedException {
    ObjectNode request = validRequest();
    request.remove(DECAY);

    Answer answer = send(POST, SIMULATIONS, request.toString());

    assertError(answer, 400);
    assertThat(problemFields(answer)).containsExactly(DECAY);
  }

  @Test
  void bodyThatIsNotJsonIsBadRequest() throws IOException, InterruptedException {
    Answer notJson = send(POST, SIMULATIONS, "{ this is not JSON");

    assertError(notJson, 400);
    assertThat(notJson.body().get(MESSAGE).asText()).contains("not valid JSON");
    assertError(send(POST, SIMULATIONS, ""), 400);
    assertError(send(POST, SIMULATIONS, "[]"), 400);
  }

  @Test
  void valueOfTheWrongKindIsNamedWithoutGivingClassesAway()
      throws IOException, InterruptedException {
    ObjectNode unknownDecay = validRequest();
    part(unknownDecay, DECAY).put("type", "TELEPORTATION");
    ObjectNode unknownValue = validRequest();
    part(unknownValue, "source").put("colour", "blue");
    ObjectNode wrongForm = validRequest();
    wrongForm.put(BEAM_SIZE, "large");

    List<Answer> answers =
        List.of(
            send(POST, SIMULATIONS, unknownDecay.toString()),
            send(POST, SIMULATIONS, unknownValue.toString()),
            send(POST, SIMULATIONS, wrongForm.toString()));

    assertThat(answers)
        .allSatisfy(answer -> {
          assertError(answer, 400);
          assertThat(answer.body().toString())
              .doesNotContain("aleksamcode")
              .doesNotContain("java.");
        });
    assertThat(answers)
        .as("%s", answers)
        .extracting(SimulationApiTest::problemFields)
        .containsExactly(List.of(DECAY), List.of("source.colour"), List.of(BEAM_SIZE));
  }

  @Test
  void waitingSimulationIsStoppedAtOnce() throws IOException, InterruptedException {
    String id = create();

    Answer stopped = send(POST, one(id) + STOP, null);

    assertThat(stopped.status()).isEqualTo(200);
    assertThat(stopped.body().get(STATUS).asText()).isEqualTo("STOPPED");
    assertError(send(POST, one(id) + STOP, null), 409);
  }

  @Test
  void runningSimulationIsStillRunningWhenStopIsAnswered()
      throws IOException, InterruptedException {
    String id = create();
    List<Answer> answers = new ArrayList<>();
    sessions.beforeRun(run -> {
      if (run == 3) {
        answers.add(stop(id));
      }
    });

    runHandedOver();

    assertThat(answers)
        .singleElement()
        .satisfies(answer -> {
          assertThat(answer.status()).isEqualTo(200);
          assertThat(answer.body().get(STATUS).asText()).isEqualTo("RUNNING");
        });
    assertThat(get(one(id)).body().get(STATUS).asText()).isEqualTo("STOPPED");
    assertThat(get(one(id)).body().get(COMPLETED_RUNS).asInt()).isEqualTo(3);
  }

  private Answer stop(String id) {
    try {
      return send(POST, one(id) + STOP, null);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  @Test
  void finishedSimulationContinuesToHigherTarget() throws IOException, InterruptedException {
    String id = createAndRun();

    Answer resumed = send(POST, one(id) + RESUME, "{\"targetRuns\": 8}");

    assertThat(resumed.status()).isEqualTo(200);
    assertThat(resumed.body().get(STATUS).asText()).isEqualTo("QUEUED");
    assertThat(resumed.body().get(TARGET_RUNS).asInt()).isEqualTo(8);
    runHandedOver();
    assertThat(get(one(id)).body().get(COMPLETED_RUNS).asInt()).isEqualTo(8);
  }

  @Test
  void stoppedSimulationContinuesToItsOwnTarget() throws IOException, InterruptedException {
    String id = create();
    send(POST, one(id) + STOP, null);

    Answer resumed = send(POST, one(id) + RESUME, EMPTY_OBJECT);

    assertThat(resumed.status()).isEqualTo(200);
    assertThat(resumed.body().get(TARGET_RUNS).asInt()).isEqualTo(RUNS);
  }

  @Test
  void simulationThatCannotBeContinuedIsRefused() throws IOException, InterruptedException {
    String finished = createAndRun();
    String stopped = create();
    send(POST, one(stopped) + STOP, null);

    Answer nothingLeft = send(POST, one(finished) + RESUME, EMPTY_OBJECT);
    Answer notPositive = send(POST, one(finished) + RESUME, "{\"targetRuns\": 0}");

    assertError(nothingLeft, 400);
    assertThat(nothingLeft.body().get(MESSAGE).asText()).contains("already completed");
    assertError(notPositive, 400);
    assertThat(problemFields(notPositive)).containsExactly(TARGET_RUNS);
    assertError(send(POST, one(stopped) + RESUME, "{\"targetRuns\": \"many\"}"), 400);
    assertError(send(POST, one(create()) + RESUME, EMPTY_OBJECT), 409);
  }

  @Test
  void removedSimulationIsGone() throws IOException, InterruptedException {
    String id = createAndRun();

    HttpResponse<String> removed =
        client.send(
            HttpRequest.newBuilder(URI.create(address() + one(id))).DELETE().build(),
            HttpResponse.BodyHandlers.ofString());

    assertThat(removed.statusCode()).isEqualTo(204);
    assertThat(removed.body()).isEmpty();
    assertError(get(one(id)), 404);
  }

  @Test
  void waitingSimulationCannotBeRemoved() throws IOException, InterruptedException {
    String id = create();

    Answer answer = send(DELETE, one(id), null);

    assertError(answer, 409);
    assertThat(answer.body().get(MESSAGE).asText()).contains("stop it first");
    assertThat(get(one(id)).status()).isEqualTo(200);
  }

  @Test
  void runsAreListedWithoutTheirSamples() throws IOException, InterruptedException {
    String id = createAndRun();

    Answer runs = get(one(id) + "/runs");

    assertThat(runs.status()).isEqualTo(200);
    assertThat(runs.body()).hasSize(RUNS);
    JsonNode first = runs.body().get(0);
    assertThat(first.get("run").asInt()).isEqualTo(1);
    assertThat(first.get("particleCount").asLong()).isEqualTo(200);
    assertThat(first.get("meanEnergy").asDouble()).isPositive();
    assertThat(first.get("chargeHistogram")).hasSize(20);
    assertThat(first.get("decayMode").asText()).isIn("IDENTICAL", "FLUCTUATION", "PAIR_PRODUCTION");
    assertThat(first.has("sample")).isFalse();
    assertThat(first.has("exampleCollisions")).isFalse();
    assertThat(get(one(create()) + "/runs").body()).isEmpty();
  }

  @Test
  void oneRunIsGivenInFull() throws IOException, InterruptedException {
    String id = createAndRun();

    Answer run = get(one(id) + "/runs/2");

    assertThat(run.status()).isEqualTo(200);
    assertThat(run.body().get("run").asInt()).isEqualTo(2);
    assertThat(run.body().get("sample")).hasSize(50);
    assertThat(run.body().get("sample").get(0).has("energy")).isTrue();
    assertThat(run.body().get("exampleCollisions")).isNotEmpty();
    assertThat(run.body().get("exampleCollisions").get(0).get("outcome").has("collisionPenalty"))
        .isTrue();
    assertError(get(one(id) + "/runs/99"), 404);
  }

  @Test
  void snapshotSaysWhereTheBeamWasSaved() throws IOException, InterruptedException {
    String id = createAndRun();

    Answer snapshot = get(one(id) + "/snapshot");

    assertThat(snapshot.status()).isEqualTo(200);
    assertThat(snapshot.body().get("run").asInt()).isEqualTo(RUNS);
    assertThat(snapshot.body().get("location").asText()).isEqualTo("s3a://beams/simulations/" + id);
    assertThat(snapshot.body().get("particleCount").asLong()).isEqualTo(200);
    assertError(get(one(create()) + "/snapshot"), 404);
  }

  @Test
  void addressNothingAnswersToIsNotFound() throws IOException, InterruptedException {
    assertError(get("/api/particles"), 404);
  }

  @Test
  void faultOfTheServerIsNotExplainedToTheCaller() throws IOException, InterruptedException {
    String id = createAndRun();
    sessions.makeDeletingFail();

    Answer answer = send(DELETE, one(id), null);

    assertError(answer, 500);
    assertThat(answer.body().get(MESSAGE).asText())
        .isEqualTo("The server could not carry out the request")
        .doesNotContain("storage");
    assertThat(get(one(id)).status()).isEqualTo(200);
  }

  @Test
  void partsOfTheServerMustBePresent() {
    HttpSettings settings = new HttpSettings(LOOPBACK, 0);

    assertThatNullPointerException().isThrownBy(() -> new WebServer(null, List.of()));
    assertThatNullPointerException().isThrownBy(() -> new WebServer(settings, null));
    assertThatNullPointerException().isThrownBy(() -> new SimulationController(null));
    assertThatNullPointerException().isThrownBy(() -> new RequestValidator(null));
  }
}
