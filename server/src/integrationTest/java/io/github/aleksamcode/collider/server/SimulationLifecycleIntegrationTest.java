package io.github.aleksamcode.collider.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec;
import io.github.aleksamcode.collider.server.simulation.SimulationStatus;
import io.github.aleksamcode.collider.server.simulation.SnapshotRecord;
import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Runs simulations through the service of a {@link RunningServer}: real worker threads, Spark,
 * PostgreSQL and storage. Needs Docker.
 */
@Timeout(600)
class SimulationLifecycleIntegrationTest {

  private static final Duration PATIENCE = Duration.ofMinutes(4);

  private static RunningServer server;
  private static SimulationService service;

  @BeforeAll
  static void startServer() {
    server = RunningServer.shared();
    service = server.service();
  }

  private static SimulationSpec spec(int runs) {
    return SimulationSpec.from(
        SimulationConfig.builder()
            .beamSize(1_000)
            .numberOfSeeds(200)
            .crossingsPerRun(10)
            .runs(runs)
            .seed(2026)
            .build(),
        4);
  }

  /** Waits until the stored simulation is as asked, and returns it. */
  private static Simulation await(UUID id, Predicate<Simulation> condition)
      throws InterruptedException {
    long deadline = System.nanoTime() + PATIENCE.toNanos();
    while (true) {
      Simulation simulation = service.find(id).orElseThrow();
      if (condition.test(simulation)) {
        return simulation;
      }
      assertThat(simulation.status())
          .as("simulation failed: %s", simulation.error())
          .isNotEqualTo(SimulationStatus.FAILED);
      assertThat(System.nanoTime()).as("waited too long for %s", simulation).isLessThan(deadline);
      Thread.sleep(100);
    }
  }

  private static Simulation awaitStatus(UUID id, SimulationStatus status)
      throws InterruptedException {
    return await(id, simulation -> simulation.status() == status);
  }

  @Test
  void simulationRunsToItsEndWithSummariesAndSnapshot() throws IOException, InterruptedException {
    Simulation created = service.create(spec(3));

    Simulation finished = awaitStatus(created.id(), SimulationStatus.FINISHED);

    assertThat(finished.completedRuns()).isEqualTo(3);
    assertThat(service.summaries(created.id()))
        .extracting(RunSummary::run)
        .containsExactly(1, 2, 3);
    RunSummary first = service.summary(created.id(), 1).orElseThrow();
    assertThat(first.particleCount()).isEqualTo(1_000);
    assertThat(first.sample()).hasSize(50);
    Optional<SnapshotRecord> snapshot = service.latestSnapshot(created.id());
    assertThat(snapshot).map(SnapshotRecord::run).contains(3);
    assertThat(snapshot).map(SnapshotRecord::particleCount).contains(1_000L);
    assertThat(snapshot)
        .map(SnapshotRecord::location)
        .contains("s3a://" + RunningServer.BUCKET + "/simulations/" + created.id());
    assertThat(server.filesOf(created.id())).contains(".parquet");
  }

  @Test
  void continuedSimulationGivesTheResultsOfOneThatWasNeverInterrupted()
      throws InterruptedException {
    Simulation interrupted = service.create(spec(3));
    awaitStatus(interrupted.id(), SimulationStatus.FINISHED);

    // Continues from the snapshot in storage, in a new beam session.
    service.resume(interrupted.id(), OptionalInt.of(6));
    Simulation continued =
        await(
            interrupted.id(),
            simulation ->
                simulation.status() == SimulationStatus.FINISHED
                    && simulation.completedRuns() == 6);
    Simulation whole = service.create(spec(6));
    awaitStatus(whole.id(), SimulationStatus.FINISHED);

    assertThat(continued.targetRuns()).isEqualTo(6);
    assertThat(service.summaries(interrupted.id())).hasSize(6);
    assertThat(service.summaries(interrupted.id())).isEqualTo(service.summaries(whole.id()));
  }

  @Test
  void runningSimulationStopsAfterItsCurrentRunAndCanBeContinued() throws InterruptedException {
    Simulation created = service.create(spec(10_000));
    await(created.id(), simulation -> simulation.completedRuns() >= 1);

    service.stop(created.id());
    Simulation stopped = awaitStatus(created.id(), SimulationStatus.STOPPED);

    assertThat(stopped.completedRuns()).isBetween(1, 9_999);
    assertThat(service.latestSnapshot(created.id()))
        .map(SnapshotRecord::run)
        .contains(stopped.completedRuns());
    assertThat(service.summaries(created.id())).hasSize(stopped.completedRuns());

    int target = stopped.completedRuns() + 1;
    service.resume(created.id(), OptionalInt.of(target));
    Simulation finished =
        await(
            created.id(),
            simulation ->
                simulation.status() == SimulationStatus.FINISHED
                    && simulation.completedRuns() == target);
    assertThat(finished.targetRuns()).isEqualTo(target);
  }

  @Test
  void removingSimulationRemovesItsSnapshotFromStorage() throws IOException, InterruptedException {
    Simulation created = service.create(spec(2));
    awaitStatus(created.id(), SimulationStatus.FINISHED);
    assertThat(server.filesOf(created.id())).isNotBlank();

    assertThat(service.delete(created.id())).isTrue();

    assertThat(server.filesOf(created.id())).isBlank();
    assertThat(service.find(created.id())).isEmpty();
    assertThat(service.summaries(created.id())).isEmpty();
  }

  @Test
  void removingSimulationThatNeverRanNeedsNoSnapshot() {
    Simulation waiting = service.create(spec(10_000));
    Simulation queuedBehindIt = service.create(spec(2));
    service.stop(queuedBehindIt.id());
    service.stop(waiting.id());

    assertThat(service.delete(queuedBehindIt.id())).isTrue();
  }
}
