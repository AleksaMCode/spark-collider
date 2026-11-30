package io.github.aleksamcode.collider.server;

import io.avaje.http.api.AvajeJavalinPlugin;
import io.avaje.http.api.Validator;
import io.avaje.inject.Bean;
import io.avaje.inject.Factory;
import io.github.aleksamcode.collider.server.api.EventRoutes;
import io.github.aleksamcode.collider.server.api.EventStreams;
import io.github.aleksamcode.collider.server.api.RequestValidator;
import io.github.aleksamcode.collider.server.api.WebServer;
import io.github.aleksamcode.collider.server.config.ServerConfig;
import io.github.aleksamcode.collider.server.persistence.Database;
import io.github.aleksamcode.collider.server.simulation.BeamSessions;
import io.github.aleksamcode.collider.server.simulation.RunSummaryRepository;
import io.github.aleksamcode.collider.server.simulation.SimulationEvents;
import io.github.aleksamcode.collider.server.simulation.SimulationRepository;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import io.github.aleksamcode.collider.server.simulation.SimulationWorkers;
import io.github.aleksamcode.collider.server.simulation.SnapshotRepository;
import io.github.aleksamcode.collider.server.spark.SparkBeamSessions;
import java.time.Clock;
import java.time.Duration;
import java.time.InstantSource;
import java.util.List;

/**
 * Says how the objects the server is made of are created from each other. Avaje Inject reads this
 * while compiling and generates the code that builds them in the right order, so the classes
 * themselves stay free of wiring.
 *
 * <p>When the server stops, the objects are closed in the order of their {@code destroyPriority},
 * lowest first:
 *
 * <ol>
 *   <li>Simulations are told to pause after their current run. This only sets a mark, so it comes
 *       first: nothing that follows, however long it takes, lets a simulation start another run.
 *   <li>The web server stops taking requests, which also ends the open event streams.
 *   <li>The event streams stop their own thread.
 *   <li>The workers are given time to let the running simulations reach the end of their run.
 *   <li>Spark and then the database are closed.
 * </ol>
 *
 * <p>The controllers are not listed here. They are marked as such where they are written, and the
 * routes generated from them are found by their type.
 */
@Factory
final class ServerBeans {

  /** The method that releases what an object holds, called when the server stops. */
  private static final String CLOSE = "close";

  /** How often an event stream with nothing to say is sent a line to keep it open. */
  private static final Duration STREAM_HEARTBEAT = Duration.ofSeconds(15);

  /** How long running simulations get to finish their current run when the server stops. */
  private static final Duration SHUTDOWN_PATIENCE = Duration.ofSeconds(30);

  @Bean
  ServerConfig config() {
    return ServerConfig.load();
  }

  @Bean
  InstantSource clock() {
    return Clock.systemUTC();
  }

  @Bean(destroyMethod = CLOSE, destroyPriority = 400)
  Database database(ServerConfig config) {
    return new Database(config.database());
  }

  @Bean
  SimulationRepository simulations(Database database) {
    return database.simulations();
  }

  @Bean
  RunSummaryRepository runSummaries(Database database) {
    return database.runSummaries();
  }

  @Bean
  SnapshotRepository snapshots(Database database) {
    return database.snapshots();
  }

  @Bean(destroyMethod = CLOSE, destroyPriority = 300)
  SparkBeamSessions beamSessions(ServerConfig config) {
    return SparkBeamSessions.start(config.spark(), config.storage());
  }

  @Bean(destroyMethod = CLOSE, destroyPriority = 200)
  SimulationWorkers workers(ServerConfig config) {
    return new SimulationWorkers(config.simulations().maxConcurrent(), SHUTDOWN_PATIENCE);
  }

  @Bean(initMethod = "recover", destroyMethod = "shutDown", destroyPriority = 10)
  SimulationService simulationService(
      SimulationRepository simulations,
      RunSummaryRepository runSummaries,
      SnapshotRepository snapshots,
      BeamSessions sessions,
      ServerConfig config,
      InstantSource clock,
      SimulationEvents events,
      SimulationWorkers workers) {
    return new SimulationService(
        simulations,
        runSummaries,
        snapshots,
        sessions,
        config.simulations(),
        config.storage(),
        clock,
        events,
        workers);
  }

  @Bean
  SimulationEvents simulationEvents() {
    return new SimulationEvents();
  }

  @Bean(destroyMethod = CLOSE, destroyPriority = 60)
  EventStreams eventStreams(SimulationService service, SimulationEvents events) {
    EventStreams streams = new EventStreams(service, STREAM_HEARTBEAT);
    events.subscribe(streams);
    return streams;
  }

  @Bean
  AvajeJavalinPlugin eventRoutes(SimulationService service, EventStreams streams) {
    return new EventRoutes(service, streams);
  }

  @Bean
  Validator requestValidator() {
    return new RequestValidator();
  }

  @Bean(initMethod = "start", destroyMethod = CLOSE, destroyPriority = 50)
  WebServer webServer(ServerConfig config, List<AvajeJavalinPlugin> routes) {
    return new WebServer(config.http(), routes);
  }
}
