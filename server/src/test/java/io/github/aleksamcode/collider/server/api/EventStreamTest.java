package io.github.aleksamcode.collider.server.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Semaphore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Listens to the event streams over HTTP, as a browser would, while simulations are created, run
 * and removed behind them.
 */
// Every listener a test opens is closed after the test, together with the others.
@SuppressWarnings("PMD.CloseResource")
@Timeout(60)
class EventStreamTest {

  private static final String RUN_NUMBER = "run";
  private static final String STATUS = "status";
  private static final String FINISHED = "FINISHED";
  private static final String COMPLETED_RUNS = "completedRuns";
  private static final String ID = "id";
  private static final ObjectMapper JSON = WebServer.jsonMapper();

  private final ApiFixture api = new ApiFixture();
  private final SimulationService service = api.service();
  private final EventStreams streams = api.streams();
  private final List<StreamListener> listeners = new ArrayList<>();
  private final HttpClient client = HttpClient.newHttpClient();

  @AfterEach
  void stopServer() {
    listeners.forEach(StreamListener::close);
    api.close();
    client.close();
  }

  /** Starts listening to a stream, and waits until the server has opened it. */
  private StreamListener listen(String path) throws InterruptedException {
    int openBefore = streams.open();
    StreamListener listener = new StreamListener(client, URI.create(api.address() + path));
    listeners.add(listener);
    while (streams.open() == openBefore) {
      Thread.sleep(10);
    }
    return listener;
  }

  private static String one(UUID id) {
    return EventRoutes.ONE.replace("{id}", id.toString());
  }

  /** Reads events until one says a simulation has finished, and returns them all. */
  private static List<StreamListener.Event> untilFinished(StreamListener listener)
      throws InterruptedException, JsonProcessingException {
    List<StreamListener.Event> events = new ArrayList<>();
    while (true) {
      StreamListener.Event event = listener.next();
      events.add(event);
      if (EventStreams.SIMULATION.equals(event.name())
          && FINISHED.equals(data(event).get(STATUS).asText())) {
        return events;
      }
    }
  }

  private static JsonNode data(StreamListener.Event event) throws JsonProcessingException {
    return JSON.readTree(event.data());
  }

  @Test
  void streamAboutSimulationStartsWithTheSimulationAsItIs()
      throws InterruptedException, JsonProcessingException {
    Simulation created = service.create(ApiFixture.SPEC);

    StreamListener.Event first = listen(one(created.id())).next();

    assertThat(first.name()).isEqualTo(EventStreams.SIMULATION);
    assertThat(data(first).get(ID).asText()).isEqualTo(created.id().toString());
    assertThat(data(first).get(STATUS).asText()).isEqualTo("QUEUED");
    assertThat(data(first).get("spec").get("beamSize").asInt()).isEqualTo(200);
  }

  @Test
  void runsAndChangesOfSimulationArriveInTheOrderTheyHappened()
      throws InterruptedException, JsonProcessingException {
    StreamListener listener = listen(one(service.create(ApiFixture.SPEC).id()));
    List<StreamListener.Event> events = new ArrayList<>(List.of(listener.next()));

    api.runHandedOver();

    events.addAll(untilFinished(listener));
    List<Integer> runs = new ArrayList<>();
    List<String> statuses = new ArrayList<>();
    List<Integer> progress = new ArrayList<>();
    List<Integer> saved = new ArrayList<>();
    for (StreamListener.Event event : events) {
      if (EventStreams.SNAPSHOT.equals(event.name())) {
        JsonNode snapshot = data(event);
        saved.add(snapshot.get(RUN_NUMBER).asInt());
        // The beam is saved once the progress of its run was told of, never ahead of it.
        assertThat(progress).last().isEqualTo(snapshot.get(RUN_NUMBER).asInt());
        assertThat(snapshot.get("particleCount").asLong()).isEqualTo(200);
        assertThat(Instant.parse(snapshot.get("savedAt").asText()))
            .isBefore(Instant.now().plusSeconds(1));
        assertThat(snapshot.has("location")).isFalse();
      } else if (EventStreams.RUN.equals(event.name())) {
        JsonNode run = data(event);
        runs.add(run.get(RUN_NUMBER).asInt());
        assertThat(run.get("particleCount").asLong()).isEqualTo(200);
        assertThat(run.has("sample")).isFalse();
        // A run that is told of has its timing. Checked for its kind first: a JSON null would
        // read as 0 and as "null".
        JsonNode duration = run.path("durationMillis");
        assertThat(duration.isIntegralNumber()).as("durationMillis of %s", run).isTrue();
        assertThat(duration.asLong()).isNotNegative();
        JsonNode completedAt = run.path("completedAt");
        assertThat(completedAt.isTextual()).as("completedAt of %s", run).isTrue();
        assertThat(Instant.parse(completedAt.asText())).isBefore(Instant.now().plusSeconds(1));
      } else {
        statuses.add(data(event).get(STATUS).asText());
        progress.add(data(event).get(COMPLETED_RUNS).asInt());
      }
    }
    assertThat(runs).containsExactly(1, 2, 3, 4, 5);
    // A snapshot every 2 runs, and one at the end.
    assertThat(saved).containsExactly(2, 4, 5);
    assertThat(statuses).startsWith("QUEUED", "RUNNING").endsWith("RUNNING", FINISHED);
    assertThat(progress).isSorted().endsWith(ApiFixture.RUNS, ApiFixture.RUNS);
    // Every run is followed by the progress it brought.
    for (int i = 0; i < events.size() - 1; i++) {
      if (EventStreams.RUN.equals(events.get(i).name())) {
        assertThat(events.get(i + 1).name()).isEqualTo(EventStreams.SIMULATION);
        assertThat(data(events.get(i + 1)).get(COMPLETED_RUNS))
            .isEqualTo(data(events.get(i)).get(RUN_NUMBER));
      }
    }
  }

  @Test
  void streamOpenedInTheMiddleOfRunsStillStartsWithTheSimulation()
      throws InterruptedException, JsonProcessingException {
    int streamsToOpen = 30;
    Simulation created = service.create(ApiFixture.SPEC);
    api.runHandedOver();
    // The worker does one run for every permit it is given, and no more. So it is certain to be
    // in the middle of its runs whenever a stream is opened, and it cannot get so far ahead of a
    // stream that the stream is closed for not keeping up, which is not what is tested here.
    Semaphore runsAllowed = new Semaphore(0);
    api.sessions().beforeRun(_ -> runsAllowed.acquireUninterruptibly());
    service.resume(created.id(), OptionalInt.of(ApiFixture.RUNS + streamsToOpen + 1));
    Thread worker = new Thread(api::runHandedOver, "worker");
    worker.start();

    List<StreamListener.Event> firstEvents = new ArrayList<>();
    for (int i = 0; i < streamsToOpen; i++) {
      // A run completes and tells of itself while the stream is being opened.
      runsAllowed.release();
      StreamListener listener =
          new StreamListener(client, URI.create(api.address() + one(created.id())));
      listeners.add(listener);
      firstEvents.add(listener.next());
    }
    assertThat(worker.isAlive()).isTrue();
    runsAllowed.release(streamsToOpen);
    worker.join();

    // Whatever was going on when a stream was opened, it began with the simulation itself.
    assertThat(firstEvents)
        .hasSize(streamsToOpen)
        .extracting(StreamListener.Event::name)
        .containsOnly(EventStreams.SIMULATION);
    assertThat(data(firstEvents.getFirst()).get(ID).asText()).isEqualTo(created.id().toString());
    assertThat(streams.open()).isEqualTo(streamsToOpen);
  }

  @Test
  void streamAboutSimulationSaysNothingOfOtherSimulations()
      throws InterruptedException, JsonProcessingException {
    String followed = service.create(ApiFixture.SPEC).id().toString();
    StreamListener listener = listen(one(UUID.fromString(followed)));
    service.create(ApiFixture.SPEC);

    api.runHandedOver();

    assertThat(untilFinished(listener))
        .filteredOn(event -> EventStreams.SIMULATION.equals(event.name()))
        .allSatisfy(event -> assertThat(data(event).get(ID).asText()).isEqualTo(followed));
  }

  @Test
  void streamAboutAllCarriesEverySimulationButNoRuns()
      throws InterruptedException, JsonProcessingException {
    StreamListener listener = listen(EventRoutes.ALL);

    createTwoAndRunThem();

    List<StreamListener.Event> events = new ArrayList<>(untilFinished(listener));
    events.addAll(untilFinished(listener));
    assertThat(events).extracting(StreamListener.Event::name).containsOnly(EventStreams.SIMULATION);
    assertThat(data(events.getFirst()).get(STATUS).asText()).isEqualTo("QUEUED");
    List<String> finished = new ArrayList<>();
    for (StreamListener.Event event : events) {
      if (FINISHED.equals(data(event).get(STATUS).asText())) {
        finished.add(data(event).get(ID).asText());
      }
    }
    assertThat(finished)
        .containsExactlyInAnyOrderElementsOf(
            service.findAll().stream().map(simulation -> simulation.id().toString()).toList())
        .hasSize(2);
  }

  private void createTwoAndRunThem() {
    service.create(ApiFixture.SPEC);
    service.create(ApiFixture.SPEC);
    api.runHandedOver();
  }

  @Test
  void removingSimulationIsAnnouncedAndEndsItsStream()
      throws InterruptedException, JsonProcessingException {
    Simulation created = service.create(ApiFixture.SPEC);
    api.runHandedOver();
    StreamListener one = listen(one(created.id()));
    assertThat(one.next().name()).isEqualTo(EventStreams.SIMULATION);
    StreamListener all = listen(EventRoutes.ALL);

    service.delete(created.id());

    assertThat(List.of(all.next(), one.next()))
        .allSatisfy(event -> {
          assertThat(event.name()).isEqualTo(EventStreams.REMOVED);
          assertThat(data(event).get(ID).asText()).isEqualTo(created.id().toString());
        });
    assertThat(one.awaitEnd()).isTrue();
    // The stream about all simulations stays open.
    assertThat(streams.open()).isEqualTo(1);
  }

  @Test
  void streamWhoseSimulationIsGoneByTheTimeItStartsIsToldSoAndEnded()
      throws InterruptedException, JsonProcessingException {
    Simulation created = service.create(ApiFixture.SPEC);
    // The request for the stream finds the simulation, and it is removed right after: by the
    // time the stream is started there is nothing to begin with.
    api.store().removeAfterNextFind(created.id());

    StreamListener listener =
        new StreamListener(client, URI.create(api.address() + one(created.id())));
    listeners.add(listener);

    StreamListener.Event only = listener.next();
    assertThat(only.name()).isEqualTo(EventStreams.REMOVED);
    assertThat(data(only).get(ID).asText()).isEqualTo(created.id().toString());
    // Not left open with nothing to say, kept alive by comment lines.
    assertThat(listener.awaitEnd()).isTrue();
    assertThat(streams.open()).isZero();
  }

  @Test
  void quietStreamIsKeptOpenByCommentLines() throws InterruptedException {
    StreamListener listener = listen(EventRoutes.ALL);

    assertThat(listener.awaitComments(3)).isTrue();
    assertThat(streams.open()).isEqualTo(1);
  }

  @Test
  void streamOfBrowserThatLeftIsForgotten() throws InterruptedException {
    StreamListener listener = listen(EventRoutes.ALL);
    assertThat(streams.open()).isEqualTo(1);

    listener.close();

    // Noticed at the latest when the next comment line cannot be written.
    while (streams.open() > 0) {
      Thread.sleep(20);
    }
    assertThat(streams.open()).isZero();
  }

  @Test
  void streamAboutUnknownSimulationIsRefusedWithAnOrdinaryError()
      throws IOException, InterruptedException {
    HttpResponse<String> unknown = get(one(UUID.randomUUID()));
    HttpResponse<String> malformed = get("/api/simulations/not-an-id/events");

    assertThat(unknown.statusCode()).as(unknown.body()).isEqualTo(404);
    assertThat(JSON.readTree(unknown.body()).get(STATUS).asInt()).isEqualTo(404);
    assertThat(malformed.statusCode()).as(malformed.body()).isEqualTo(400);
    assertThat(streams.open()).isZero();
  }

  private HttpResponse<String> get(String path) throws IOException, InterruptedException {
    return client.send(
        HttpRequest.newBuilder(URI.create(api.address() + path)).build(),
        HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void stoppingTheWebServerEndsOpenStreamsWithoutWaitingForThem() throws InterruptedException {
    List<StreamListener> open =
        List.of(listen(EventRoutes.ALL), listen(one(service.create(ApiFixture.SPEC).id())));
    long started = System.nanoTime();

    api.stopWebServer();

    // The server stops in this order, so stopping the web server must not hang on streams that
    // are still open: everything after it, such as pausing the workers, would have to wait.
    assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
    assertThat(open).allSatisfy(listener -> assertThat(listener.awaitEnd()).isTrue());
    assertThat(streams.open()).isZero();
  }

  @Test
  void streamOpenedAfterTheStreamsWereClosedIsEndedAtOnce() throws InterruptedException {
    streams.close();

    StreamListener late = new StreamListener(client, URI.create(api.address() + EventRoutes.ALL));
    listeners.add(late);

    assertThat(late.awaitEnd()).isTrue();
    assertThat(streams.open()).isZero();
  }

  @Test
  void noStreamOutlivesTheClosingOfTheStreamsHoweverTheTwoCoincide() throws InterruptedException {
    // Streams are opened as fast as they can be while the streams are closed in the middle of it.
    // Whichever side of the closing a request falls on, its stream has to end.
    List<StreamListener> opened = new CopyOnWriteArrayList<>();
    Thread opener =
        new Thread(
            () -> {
              for (int i = 0; i < 40; i++) {
                opened.add(new StreamListener(client, URI.create(api.address() + EventRoutes.ALL)));
              }
            },
            "opener");
    opener.start();
    while (opened.size() < 10) {
      Thread.onSpinWait();
    }

    streams.close();

    opener.join();
    listeners.addAll(opened);
    assertThat(opened).hasSize(40);
    assertThat(opened).allSatisfy(listener -> assertThat(listener.awaitEnd()).isTrue());
    assertThat(streams.open()).isZero();
  }

  @Test
  void closingTheStreamsEndsThem() throws InterruptedException {
    StreamListener listener = listen(EventRoutes.ALL);

    streams.close();

    assertThat(listener.awaitEnd()).isTrue();
    assertThat(streams.open()).isZero();
    // News that arrives afterwards is dropped quietly.
    assertThat(service.create(ApiFixture.SPEC).completedRuns()).isZero();
  }

  @Test
  void partsMustBePresentAndTheHeartbeatPositive() {
    assertThatNullPointerException()
        .isThrownBy(() -> new EventStreams(null, Duration.ofSeconds(1)));
    assertThatNullPointerException().isThrownBy(() -> new EventStreams(service, null));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new EventStreams(service, Duration.ZERO))
        .withMessageContaining("heartbeat");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new EventStreams(service, Duration.ofSeconds(1), 0))
        .withMessageContaining("waitingNews");
    assertThatNullPointerException().isThrownBy(() -> new EventRoutes(null, streams));
    assertThatNullPointerException().isThrownBy(() -> new EventRoutes(service, null));
  }
}
