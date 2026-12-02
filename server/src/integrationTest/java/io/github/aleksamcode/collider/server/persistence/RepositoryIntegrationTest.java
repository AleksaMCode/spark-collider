package io.github.aleksamcode.collider.server.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.aleksamcode.collider.engine.LocalBeamRunner;
import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.config.DatabaseSettings;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec;
import io.github.aleksamcode.collider.server.simulation.SimulationStatus;
import io.github.aleksamcode.collider.server.simulation.SnapshotRecord;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * Runs the repositories against a real PostgreSQL: a container that exists only for the duration of
 * these tests, with the schema created by the migrations. Needs Docker.
 */
class RepositoryIntegrationTest {

  // Written out in full: this class is at the number of imports the checks allow.
  private static final io.github.aleksamcode.collider.server.simulation.RunTiming TOOK =
      new io.github.aleksamcode.collider.server.simulation.RunTiming(
          java.time.Duration.ofMillis(250), Instant.parse("2026-11-30T10:00:00.123456789Z"));
  private static final String DATABASE_NAME = "collider";
  private static final String USER = "collider-test";
  private static final String PASSWORD = "collider-test-secret";
  private static final int PORT = 5432;
  private static final String LOCATION = "s3a://beams/a";

  private static final SimulationConfig CONFIG =
      SimulationConfig.builder().beamSize(200).numberOfSeeds(40).runs(3).seed(7).build();
  private static final SimulationSpec SPEC = SimulationSpec.from(CONFIG, 4);
  private static final Instant START = Instant.parse("2026-11-29T10:00:00Z");

  private static GenericContainer<?> postgres;
  private static Database database;
  private static JooqSimulationRepository simulations;
  private static JooqRunSummaryRepository summaries;
  private static JooqSnapshotRepository snapshots;

  @BeforeAll
  static void startDatabase() {
    postgres =
        new GenericContainer<>(DockerImageName.parse(System.getProperty("collider.postgres.image")))
            .withEnv("POSTGRES_DB", DATABASE_NAME)
            .withEnv("POSTGRES_USER", USER)
            .withEnv("POSTGRES_PASSWORD", PASSWORD)
            .withExposedPorts(PORT)
            // PostgreSQL starts twice in a new container, and is only usable the second time.
            .waitingFor(
                Wait.forLogMessage(".*database system is ready to accept connections.*\\s", 2));
    postgres.start();
    database = new Database(settings(PASSWORD));
    simulations = new JooqSimulationRepository(database.dsl());
    summaries = new JooqRunSummaryRepository(database.dsl());
    snapshots = new JooqSnapshotRepository(database.dsl());
  }

  private static DatabaseSettings settings(String password) {
    return new DatabaseSettings(url(DATABASE_NAME), USER, password);
  }

  private static String url(String databaseName) {
    return "jdbc:postgresql://"
        + postgres.getHost()
        + ":"
        + postgres.getMappedPort(PORT)
        + "/"
        + databaseName;
  }

  @AfterAll
  static void stopDatabase() {
    if (database != null) {
      database.close();
    }
    if (postgres != null) {
      postgres.stop();
    }
  }

  @BeforeEach
  void removeAllSimulations() {
    simulations.findAll().forEach(simulation -> simulations.delete(simulation.id()));
  }

  private static Simulation queued(int secondsAfterStart) {
    return Simulation.queued(UUID.randomUUID(), SPEC, START.plusSeconds(secondsAfterStart));
  }

  @Test
  void migrationsCanBeAppliedAgainWithoutChange() {
    simulations.insert(queued(0));

    // Opening the database a second time finds every migration already applied.
    try (Database second = new Database(settings(PASSWORD))) {
      assertThat(new JooqSimulationRepository(second.dsl()).findAll()).hasSize(1);
    }
  }

  @Test
  void migrateCommandBringsNewDatabaseUpToDate() throws SQLException {
    database.dsl().execute("CREATE DATABASE migrate_check");
    DatabaseSettings fresh = new DatabaseSettings(url("migrate_check"), USER, PASSWORD);
    System.setProperty("db.url", fresh.url());
    System.setProperty("db.user", fresh.user());
    System.setProperty("db.password", fresh.password());
    try {
      MigrateDatabase.main(new String[0]);
    } finally {
      System.clearProperty("db.url");
      System.clearProperty("db.user");
      System.clearProperty("db.password");
    }

    // Looked at directly, because opening the database through the server would migrate it.
    try (Connection connection =
            DriverManager.getConnection(fresh.url(), fresh.user(), fresh.password());
        Statement statement = connection.createStatement();
        ResultSet tables =
            statement.executeQuery(
                "SELECT count(*) FROM information_schema.tables"
                    + " WHERE table_name IN ('simulation', 'run_summary', 'beam_snapshot')")) {
      int found = 0;
      if (tables.next()) {
        found = tables.getInt(1);
      }
      assertThat(found).isEqualTo(3);
    }
  }

  @Test
  void databaseHandsOutItsRepositories() {
    Simulation simulation = queued(0);

    database.simulations().insert(simulation);
    database.runSummaries().save(simulation.id(), new LocalBeamRunner(CONFIG).runOnce(), TOOK);
    database.snapshots().save(new SnapshotRecord(simulation.id(), 1, LOCATION, 200, START));

    assertThat(simulations.find(simulation.id())).contains(simulation);
    assertThat(summaries.findAll(simulation.id())).hasSize(1);
    assertThat(snapshots.latest(simulation.id())).isPresent();
  }

  @Test
  void snapshotsTakenBeforeRunCanBeForgotten() {
    Simulation simulation = queued(0);
    Simulation other = queued(1);
    simulations.insert(simulation);
    simulations.insert(other);
    SnapshotRecord kept = new SnapshotRecord(simulation.id(), 20, LOCATION, 200, START);
    SnapshotRecord untouched = new SnapshotRecord(other.id(), 5, "s3a://beams/b", 200, START);
    snapshots.save(new SnapshotRecord(simulation.id(), 10, LOCATION, 200, START));
    snapshots.save(kept);
    snapshots.save(untouched);

    snapshots.deleteBefore(simulation.id(), 20);

    assertThat(snapshots.latest(simulation.id())).contains(kept);
    assertThat(snapshots.latest(other.id())).contains(untouched);
    snapshots.deleteBefore(simulation.id(), 21);
    assertThat(snapshots.latest(simulation.id())).isEmpty();
  }

  @Test
  void wrongPasswordIsReported() {
    assertThatThrownBy(() -> new Database(settings("not-the-password")))
        .hasStackTraceContaining("password authentication failed");
  }

  /** The statements of a migration, as packaged with the server. */
  private static String migration(String name) throws IOException {
    try (InputStream file =
        RepositoryIntegrationTest.class.getResourceAsStream("/db/migration/" + name)) {
      assertThat(file).as(name).isNotNull();
      return new String(file.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  @Test
  void simulationStoredBeforePartitionsWerePartOfItsSettingsGetsTheOldDefault() throws IOException {
    Simulation old = queued(0);
    Simulation current = queued(1);
    simulations.insert(old);
    simulations.insert(current);
    // As it was stored by the server before the settings had a number of partitions.
    database
        .dsl()
        .execute("UPDATE simulation SET spec = spec - 'partitions' WHERE id = ?", old.id());
    assertThat(simulations.find(old.id()).orElseThrow().spec().partitions()).isZero();

    database.dsl().execute(migration("V2__add_partitions_to_stored_settings.sql"));

    SimulationSpec migrated = simulations.find(old.id()).orElseThrow().spec();
    assertThat(migrated.partitions()).isEqualTo(8);
    // Everything else is as it was, and the settings can be run again.
    assertThat(migrated.toConfig()).isEqualTo(old.spec().toConfig());
    // A simulation that has the value keeps it.
    assertThat(simulations.find(current.id())).contains(current);
    assertThat(current.spec().partitions()).isEqualTo(4);
  }

  @Test
  void storedSimulationIsFoundUnchanged() {
    Simulation simulation = queued(0);

    simulations.insert(simulation);

    assertThat(simulations.find(simulation.id())).contains(simulation);
    assertThat(simulations.find(UUID.randomUUID())).isEmpty();
  }

  @Test
  void simulationBuiltDirectlyWithFinerTimesIsFoundUnchanged() {
    Instant fine = Instant.parse("2026-11-29T10:00:00.123456789Z");
    Simulation simulation =
        new Simulation(
            UUID.randomUUID(), SPEC, SimulationStatus.QUEUED, 0, 3, Optional.empty(), fine, fine);

    simulations.insert(simulation);

    assertThat(simulations.find(simulation.id())).contains(simulation);
  }

  @Test
  void nameIsStoredWithSimulationAndChangedApartFromItsProgress() {
    Simulation unnamed = queued(0);
    Simulation named = queued(10).renamed(Optional.of("First try"), START.plusSeconds(10));
    simulations.insert(unnamed);
    simulations.insert(named);

    assertThat(simulations.find(unnamed.id())).contains(unnamed);
    assertThat(simulations.find(named.id())).contains(named);
    assertThat(simulations.nameOf(named.id())).contains("First try");
    assertThat(simulations.nameOf(unnamed.id())).isEmpty();
    assertThat(simulations.nameOf(UUID.randomUUID())).isEmpty();

    // Called something else, at a later moment.
    Instant later = START.plusSeconds(60);
    assertThat(simulations.rename(named.id(), Optional.of("Second try"), later)).isTrue();
    assertThat(simulations.find(named.id()))
        .contains(named.renamed(Optional.of("Second try"), later));

    // Progress that is stored by someone who still knows it under its first name does not put
    // that name back.
    Simulation running = named.withStatus(SimulationStatus.RUNNING, later.plusSeconds(1));
    assertThat(simulations.update(running)).isTrue();
    assertThat(simulations.find(named.id())).contains(running.withName(Optional.of("Second try")));

    // Its name taken away, and a simulation that is not there.
    assertThat(simulations.rename(named.id(), Optional.empty(), later)).isTrue();
    assertThat(simulations.nameOf(named.id())).isEmpty();
    assertThat(simulations.rename(UUID.randomUUID(), Optional.of("Nobody"), later)).isFalse();
  }

  @Test
  void updateStoresStatusProgressTargetAndError() {
    Simulation simulation = queued(0);
    simulations.insert(simulation);
    Simulation failed =
        simulation
            .withStatus(SimulationStatus.RUNNING, START.plusSeconds(1))
            .withCompletedRuns(2, START.plusSeconds(2))
            .withTargetRuns(9, START.plusSeconds(3))
            .failed("the cluster went away", START.plusSeconds(4));

    assertThat(simulations.update(failed)).isTrue();

    assertThat(simulations.find(simulation.id())).contains(failed);
    assertThat(simulations.update(queued(0))).isFalse();
  }

  @Test
  void simulationsAreListedNewestFirst() {
    Simulation oldest = queued(0);
    Simulation middle = queued(10);
    Simulation newest = queued(20);
    simulations.insert(middle);
    simulations.insert(newest);
    simulations.insert(oldest);

    assertThat(simulations.findAll()).containsExactly(newest, middle, oldest);
  }

  @Test
  void simulationsAreFoundPieceByPieceAndByStatus() {
    Simulation oldest = queued(0);
    Simulation middle = queued(10);
    Simulation newest = queued(20);
    simulations.insert(oldest);
    simulations.insert(middle);
    simulations.insert(newest);
    List<SimulationStatus> any = List.of();
    List<SimulationStatus> waiting = List.of(SimulationStatus.QUEUED, SimulationStatus.STOPPED);

    assertThat(simulations.findPage(any, 2, 0)).containsExactly(newest, middle);
    assertThat(simulations.findPage(any, 2, 2)).containsExactly(oldest);
    assertThat(simulations.findPage(any, 2, 4)).isEmpty();
    assertThat(simulations.count(any)).isEqualTo(3);
    assertThat(simulations.findPage(waiting, 10, 0)).containsExactly(newest, middle, oldest);
    assertThat(simulations.count(waiting)).isEqualTo(3);
    assertThat(simulations.findPage(List.of(SimulationStatus.FAILED), 10, 0)).isEmpty();
    assertThat(simulations.count(List.of(SimulationStatus.FAILED))).isZero();
  }

  @Test
  void simulationsOfOneStatusAreListedOldestFirst() {
    Simulation first = queued(0);
    Simulation second = queued(10);
    Simulation running = queued(5).withStatus(SimulationStatus.RUNNING, START.plusSeconds(6));
    simulations.insert(second);
    simulations.insert(running);
    simulations.insert(first);

    assertThat(simulations.findByStatus(SimulationStatus.QUEUED)).containsExactly(first, second);
    assertThat(simulations.findByStatus(SimulationStatus.RUNNING)).containsExactly(running);
    assertThat(simulations.findByStatus(SimulationStatus.FINISHED)).isEmpty();
  }

  @Test
  void runSummariesAreReadBackExactlyAndInRunOrder() {
    Simulation simulation = queued(0);
    simulations.insert(simulation);
    List<RunSummary> produced = new LocalBeamRunner(CONFIG).run(3);
    assertThat(produced.getFirst().sample()).isNotEmpty();
    assertThat(produced.getFirst().exampleCollisions()).isNotEmpty();

    summaries.save(simulation.id(), produced.get(2), TOOK);
    summaries.save(simulation.id(), produced.get(0), TOOK);
    summaries.save(simulation.id(), produced.get(1), TOOK);

    assertThat(summaries.findAll(simulation.id())).isEqualTo(produced);
    assertThat(summaries.find(simulation.id(), 2)).contains(produced.get(1));
    assertThat(summaries.find(simulation.id(), 4)).isEmpty();
    // Its timing is kept with each run, the moment to the microsecond.
    assertThat(summaries.timings(simulation.id())).containsOnlyKeys(1, 2, 3).containsValue(TOOK);
    assertThat(TOOK.completedAt()).isEqualTo(Instant.parse("2026-11-30T10:00:00.123456Z"));
    assertThat(summaries.timings(UUID.randomUUID())).isEmpty();
    assertThat(summaries.findAll(UUID.randomUUID())).isEmpty();
  }

  @Test
  void savingRunSummaryAgainReplacesIt() {
    Simulation simulation = queued(0);
    simulations.insert(simulation);
    RunSummary first = new LocalBeamRunner(CONFIG).runOnce();
    RunSummary other =
        new LocalBeamRunner(SimulationConfig.builder().beamSize(200).seed(8).build()).runOnce();

    summaries.save(simulation.id(), first, TOOK);
    summaries.save(simulation.id(), other, TOOK);

    assertThat(summaries.findAll(simulation.id())).containsExactly(other);
  }

  @Test
  void latestSnapshotIsTheOneAfterTheMostRuns() {
    Simulation simulation = queued(0);
    simulations.insert(simulation);
    SnapshotRecord early = new SnapshotRecord(simulation.id(), 10, LOCATION, 200, START);
    SnapshotRecord late = new SnapshotRecord(simulation.id(), 20, "s3a://beams/b", 200, START);

    assertThat(snapshots.latest(simulation.id())).isEmpty();
    snapshots.save(late);
    snapshots.save(early);

    assertThat(snapshots.latest(simulation.id())).contains(late);
  }

  @Test
  void savingSnapshotAgainReplacesIt() {
    Simulation simulation = queued(0);
    simulations.insert(simulation);
    SnapshotRecord moved =
        new SnapshotRecord(simulation.id(), 10, "s3a://beams/moved", 300, START.plusSeconds(60));

    snapshots.save(new SnapshotRecord(simulation.id(), 10, LOCATION, 200, START));
    snapshots.save(moved);

    assertThat(snapshots.latest(simulation.id())).contains(moved);
  }

  @Test
  void deletingSimulationRemovesItsSummariesAndSnapshots() {
    Simulation simulation = queued(0);
    Simulation other = queued(1);
    simulations.insert(simulation);
    simulations.insert(other);
    summaries.save(simulation.id(), new LocalBeamRunner(CONFIG).runOnce(), TOOK);
    snapshots.save(new SnapshotRecord(simulation.id(), 1, LOCATION, 200, START));

    assertThat(simulations.delete(simulation.id())).isTrue();

    assertThat(simulations.findAll()).containsExactly(other);
    assertThat(summaries.findAll(simulation.id())).isEmpty();
    assertThat(snapshots.latest(simulation.id())).isEmpty();
    assertThat(simulations.delete(simulation.id())).isFalse();
  }
}
