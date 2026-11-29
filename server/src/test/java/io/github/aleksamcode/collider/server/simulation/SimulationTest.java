package io.github.aleksamcode.collider.server.simulation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import io.github.aleksamcode.collider.engine.SimulationConfig;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SimulationTest {

  private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
  private static final SimulationSpec SPEC =
      SimulationSpec.from(SimulationConfig.builder().runs(8).seed(1).build(), 4);
  private static final Instant CREATED = Instant.parse("2026-11-29T10:00:00.123456789Z");
  private static final Instant LATER = Instant.parse("2026-11-29T10:05:00Z");

  @Test
  void newSimulationWaitsToRunTheRunsItsSettingsAskFor() {
    Simulation simulation = Simulation.queued(ID, SPEC, CREATED);

    assertThat(simulation.status()).isEqualTo(SimulationStatus.QUEUED);
    assertThat(simulation.completedRuns()).isZero();
    assertThat(simulation.targetRuns()).isEqualTo(8);
    assertThat(simulation.error()).isEmpty();
    // Times are cut to the microsecond, which is what the database keeps.
    assertThat(simulation.createdAt()).isEqualTo(Instant.parse("2026-11-29T10:00:00.123456Z"));
    assertThat(simulation.updatedAt()).isEqualTo(simulation.createdAt());
  }

  @Test
  void timesOfSimulationBuiltDirectlyAreCutToTheMicrosecondToo() {
    Instant updated = Instant.parse("2026-11-29T10:05:00.987654321Z");

    Simulation simulation =
        new Simulation(
            ID, SPEC, SimulationStatus.RUNNING, 2, 8, Optional.empty(), CREATED, updated);

    assertThat(simulation.createdAt()).isEqualTo(Instant.parse("2026-11-29T10:00:00.123456Z"));
    assertThat(simulation.updatedAt()).isEqualTo(Instant.parse("2026-11-29T10:05:00.987654Z"));
    // So it equals the same simulation with the times the database would give back.
    assertThat(simulation)
        .isEqualTo(
            new Simulation(
                ID,
                SPEC,
                SimulationStatus.RUNNING,
                2,
                8,
                Optional.empty(),
                simulation.createdAt(),
                simulation.updatedAt()));
  }

  @Test
  void statusChangesFollowTheAllowedTransitions() {
    Simulation running =
        Simulation.queued(ID, SPEC, CREATED).withStatus(SimulationStatus.RUNNING, LATER);

    assertThat(running.status()).isEqualTo(SimulationStatus.RUNNING);
    assertThat(running.updatedAt()).isEqualTo(LATER);
    assertThat(running.createdAt()).isEqualTo(Simulation.queued(ID, SPEC, CREATED).createdAt());
    assertThatIllegalStateException()
        .isThrownBy(() -> running.withStatus(SimulationStatus.QUEUED, LATER))
        .withMessageContaining("RUNNING")
        .withMessageContaining("QUEUED");
  }

  @Test
  void failedSimulationKeepsItsError() {
    Simulation failed =
        Simulation.queued(ID, SPEC, CREATED)
            .withStatus(SimulationStatus.RUNNING, LATER)
            .failed("the cluster went away", LATER);

    assertThat(failed.status()).isEqualTo(SimulationStatus.FAILED);
    assertThat(failed.error()).contains("the cluster went away");
  }

  @Test
  void progressAndTargetCanBeUpdated() {
    Simulation simulation = Simulation.queued(ID, SPEC, CREATED);

    assertThat(simulation.withCompletedRuns(3, LATER).completedRuns()).isEqualTo(3);
    assertThat(simulation.withTargetRuns(16, LATER).targetRuns()).isEqualTo(16);
    assertThat(simulation.withCompletedRuns(3, LATER).updatedAt()).isEqualTo(LATER);
  }

  @Test
  void invalidSimulationsAreRejected() {
    assertThatIllegalArgumentException()
        .isThrownBy(() ->
            new Simulation(
                ID, SPEC, SimulationStatus.QUEUED, -1, 8, Optional.empty(), CREATED, CREATED));
    assertThatIllegalArgumentException()
        .isThrownBy(() ->
            new Simulation(
                ID, SPEC, SimulationStatus.QUEUED, 0, 0, Optional.empty(), CREATED, CREATED));
    assertThatNullPointerException()
        .isThrownBy(() ->
            new Simulation(
                null, SPEC, SimulationStatus.QUEUED, 0, 8, Optional.empty(), CREATED, CREATED));
  }

  @Test
  void transitionsMatchSimulationLifecycle() {
    assertThat(successors(SimulationStatus.QUEUED))
        .containsExactlyInAnyOrder(
            SimulationStatus.RUNNING, SimulationStatus.STOPPED, SimulationStatus.FAILED);
    assertThat(successors(SimulationStatus.RUNNING))
        .containsExactlyInAnyOrder(
            SimulationStatus.FINISHED,
            SimulationStatus.STOPPED,
            SimulationStatus.FAILED,
            SimulationStatus.INTERRUPTED);
    assertThat(successors(SimulationStatus.FINISHED)).containsExactly(SimulationStatus.QUEUED);
    assertThat(successors(SimulationStatus.STOPPED)).containsExactly(SimulationStatus.QUEUED);
    assertThat(successors(SimulationStatus.INTERRUPTED)).containsExactly(SimulationStatus.QUEUED);
    assertThat(successors(SimulationStatus.FAILED)).containsExactly(SimulationStatus.QUEUED);
  }

  @Test
  void onlyWaitingAndRunningSimulationsAreActive() {
    assertThat(SimulationStatus.QUEUED.isActive()).isTrue();
    assertThat(SimulationStatus.RUNNING.isActive()).isTrue();
    assertThat(SimulationStatus.FINISHED.isActive()).isFalse();
    assertThat(SimulationStatus.STOPPED.isActive()).isFalse();
    assertThat(SimulationStatus.FAILED.isActive()).isFalse();
    assertThat(SimulationStatus.INTERRUPTED.isActive()).isFalse();
  }

  @Test
  void snapshotRecordIsValidated() {
    SnapshotRecord snapshot = new SnapshotRecord(ID, 4, "s3a://beams/x", 100, CREATED);

    assertThat(snapshot.createdAt()).isEqualTo(Instant.parse("2026-11-29T10:00:00.123456Z"));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new SnapshotRecord(ID, -1, "s3a://beams/x", 100, CREATED));
    assertThatNullPointerException()
        .isThrownBy(() -> new SnapshotRecord(ID, 4, null, 100, CREATED));
  }

  private static Set<SimulationStatus> successors(SimulationStatus status) {
    Set<SimulationStatus> successors = EnumSet.noneOf(SimulationStatus.class);
    for (SimulationStatus next : SimulationStatus.values()) {
      if (status.canBecome(next)) {
        successors.add(next);
      }
    }
    return successors;
  }
}
