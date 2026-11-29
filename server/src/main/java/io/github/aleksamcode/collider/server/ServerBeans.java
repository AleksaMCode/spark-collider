package io.github.aleksamcode.collider.server;

import io.avaje.inject.Bean;
import io.avaje.inject.Factory;
import io.github.aleksamcode.collider.server.config.ServerConfig;
import io.github.aleksamcode.collider.server.persistence.Database;
import io.github.aleksamcode.collider.server.simulation.BeamSessions;
import io.github.aleksamcode.collider.server.simulation.RunSummaryRepository;
import io.github.aleksamcode.collider.server.simulation.SimulationRepository;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import io.github.aleksamcode.collider.server.simulation.SimulationWorkers;
import io.github.aleksamcode.collider.server.simulation.SnapshotRepository;
import io.github.aleksamcode.collider.server.spark.SparkBeamSessions;
import java.time.Clock;
import java.time.Duration;
import java.time.InstantSource;

/**
 * Says how the objects the server is made of are created from each other. Avaje Inject reads this
 * while compiling and generates the code that builds them in the right order, so the classes
 * themselves stay free of wiring.
 *
 * <p>When the server stops, the objects are closed in the order of their {@code destroyPriority},
 * lowest first: simulations are told to pause, the workers are given time to let them, and only
 * then are Spark and the database closed.
 */
@Factory
final class ServerBeans {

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

  @Bean(destroyMethod = "close", destroyPriority = 400)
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

  @Bean(destroyMethod = "close", destroyPriority = 300)
  SparkBeamSessions beamSessions(ServerConfig config) {
    return SparkBeamSessions.start(config.spark(), config.storage());
  }

  @Bean(destroyMethod = "close", destroyPriority = 200)
  SimulationWorkers workers(ServerConfig config) {
    return new SimulationWorkers(config.simulations().maxConcurrent(), SHUTDOWN_PATIENCE);
  }

  @Bean(initMethod = "recover", destroyMethod = "shutDown", destroyPriority = 100)
  SimulationService simulationService(
      SimulationRepository simulations,
      RunSummaryRepository runSummaries,
      SnapshotRepository snapshots,
      BeamSessions sessions,
      ServerConfig config,
      InstantSource clock,
      SimulationWorkers workers) {
    return new SimulationService(
        simulations,
        runSummaries,
        snapshots,
        sessions,
        config.simulations(),
        config.storage(),
        clock,
        workers);
  }
}
