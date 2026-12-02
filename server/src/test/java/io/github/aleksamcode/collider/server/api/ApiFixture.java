package io.github.aleksamcode.collider.server.api;

import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.config.HttpSettings;
import io.github.aleksamcode.collider.server.config.SimulationSettings;
import io.github.aleksamcode.collider.server.config.StorageSettings;
import io.github.aleksamcode.collider.server.simulation.InMemoryStore;
import io.github.aleksamcode.collider.server.simulation.LocalBeamSessions;
import io.github.aleksamcode.collider.server.simulation.SimulationEvents;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

/**
 * The API as the tests in this package use it: a real web server on a free port, with every route
 * the server has. Behind it, simulations are kept in memory and run by the engine's single-threaded
 * runner, and only when the test says so, on the test's own thread.
 */
final class ApiFixture implements AutoCloseable {

  /** The number of runs the simulations of {@link #SPEC} ask for. */
  static final int RUNS = 5;

  /** Settings for a small simulation. */
  static final SimulationSpec SPEC =
      SimulationSpec.from(
          SimulationConfig.builder().beamSize(200).numberOfSeeds(40).runs(RUNS).seed(7).build(), 4);

  private static final String LOOPBACK = InetAddress.getLoopbackAddress().getHostAddress();

  private final LocalBeamSessions sessions = new LocalBeamSessions();
  private final InMemoryStore store = new InMemoryStore();
  private final Deque<Runnable> handedOver = new ArrayDeque<>();
  private final SimulationService service;
  private final EventStreams streams;
  private final WebServer server;

  /** Starts the server. */
  ApiFixture() {
    this(EventStreams.DEFAULT_WAITING_NEWS);
  }

  /**
   * Starts the server.
   *
   * @param waitingNews how many items of news may wait to be written to one event stream
   */
  ApiFixture(int waitingNews) {
    SimulationEvents events = new SimulationEvents();
    service =
        new SimulationService(
            store,
            store,
            store,
            sessions,
            // A snapshot every 2 runs, 50 particles per sample.
            new SimulationSettings(1, 2, 50),
            new StorageSettings("beams", Optional.empty(), "us-east-1", "key", "secret"),
            Clock.systemUTC(),
            events,
            handedOver::add);
    // A short heartbeat, so that the tests about it do not have to wait long.
    streams = new EventStreams(service, Duration.ofMillis(100), waitingNews);
    events.subscribe(streams);
    server =
        new WebServer(
            new HttpSettings(LOOPBACK, 0),
            List.of(
                new SimulationController$Route(
                    new SimulationController(service), new RequestValidator()),
                new RunExportController$Route(new RunExportController(service)),
                new ErrorController$Route(new ErrorController()),
                new EventRoutes(service, streams)));
    server.start();
  }

  /** The address the API is served at, without a path. */
  String address() {
    return server.address();
  }

  SimulationService service() {
    return service;
  }

  InMemoryStore store() {
    return store;
  }

  LocalBeamSessions sessions() {
    return sessions;
  }

  EventStreams streams() {
    return streams;
  }

  /** Runs everything handed to the workers so far, including what that hands over in turn. */
  void runHandedOver() {
    while (!handedOver.isEmpty()) {
      handedOver.remove().run();
    }
  }

  /** Stops the web server only, as the first step of stopping the whole server does. */
  void stopWebServer() {
    server.close();
  }

  /** Stops the server, in the order the real one stops in. */
  @Override
  public void close() {
    service.shutDown();
    server.close();
    streams.close();
  }
}
