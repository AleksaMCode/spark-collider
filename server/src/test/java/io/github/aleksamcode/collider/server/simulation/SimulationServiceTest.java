package io.github.aleksamcode.collider.server.simulation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.aleksamcode.collider.engine.LocalBeamRunner;
import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.engine.ScalingParameters;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.config.SimulationSettings;
import io.github.aleksamcode.collider.server.config.StorageSettings;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec.DecaySpec;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec.ScalingSpec;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec.SelectionKind;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec.SourceSpec;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * Tests the service with repositories kept in memory and beams run by the engine's single-threaded
 * runner. Work handed to the workers is collected and run when the test says so, on the test's own
 * thread, so every test is deterministic.
 */
class SimulationServiceTest {

  private static final int RUNS = 5;
  private static final SimulationConfig CONFIG =
      SimulationConfig.builder().beamSize(200).numberOfSeeds(40).runs(RUNS).seed(7).build();
  private static final SimulationSpec SPEC = SimulationSpec.from(CONFIG, 4);

  /** One simulation at a time, a snapshot every 2 runs, 50 particles per sample. */
  private static final SimulationSettings SETTINGS = new SimulationSettings(1, 2, 50);

  private static final StorageSettings STORAGE =
      new StorageSettings("beams", Optional.empty(), "us-east-1", "key", "secret");
  private static final String CLUSTER_GONE = "the cluster went away";
  private static final Instant START = Instant.parse("2026-11-29T10:00:00Z");

  private final InMemoryStore store = new InMemoryStore();
  private final LocalBeamSessions sessions = new LocalBeamSessions();
  private final Deque<Runnable> handedOver = new ArrayDeque<>();
  private long seconds;

  /** A clock that moves on a second every time it is read. */
  private final InstantSource clock = this::nextSecond;

  private final SimulationEvents events = new SimulationEvents();
  private final SimulationService service =
      new SimulationService(
          store, store, store, sessions, SETTINGS, STORAGE, clock, events, handedOver::add);

  /** Runs everything handed to the workers so far, including what that hands over in turn. */
  private void runHandedOver() {
    while (!handedOver.isEmpty()) {
      handedOver.remove().run();
    }
  }

  private Instant nextSecond() {
    Instant now = START.plusSeconds(seconds);
    seconds += 1;
    return now;
  }

  private Simulation stored(UUID id) {
    return store.find(id).orElseThrow();
  }

  private SimulationStatus statusOf(UUID id) {
    return stored(id).status();
  }

  /** What the first runs of the simulation report when nothing interrupts it. */
  private static List<RunSummary> uninterrupted(int runs) {
    return new LocalBeamRunner(CONFIG, SETTINGS.summaryOptions()).run(runs);
  }

  @Test
  void newSimulationWaitsUntilWorkerRunsIt() {
    Simulation created = service.create(SPEC);

    assertThat(created.status()).isEqualTo(SimulationStatus.QUEUED);
    assertThat(created.targetRuns()).isEqualTo(RUNS);
    assertThat(service.find(created.id())).contains(created);
    assertThat(handedOver).hasSize(1);
    assertThat(sessions.opened()).isZero();

    runHandedOver();

    Simulation finished = stored(created.id());
    assertThat(finished.status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(finished.completedRuns()).isEqualTo(RUNS);
    assertThat(finished.error()).isEmpty();
    assertThat(finished.updatedAt()).isAfter(created.updatedAt());
    assertThat(sessions.partitionsAsked()).containsExactly(4);
    assertThat(sessions.closed()).isEqualTo(1);
  }

  @Test
  void runIsNeverSaidToHaveTakenLessThanNoTime() {
    // A clock that is set back between the start of a run and its end.
    InstantSource backwards =
        () -> START.minusSeconds(nextSecond().getEpochSecond() - START.getEpochSecond());
    SimulationService onSuchMachine =
        new SimulationService(
            store, store, store, sessions, SETTINGS, STORAGE, backwards, events, handedOver::add);
    Simulation created = onSuchMachine.create(SPEC);

    runHandedOver();

    assertThat(onSuchMachine.timings(created.id()))
        .hasSize(RUNS)
        .allSatisfy((run, timing) -> assertThat(timing.took()).isZero());
  }

  @Test
  void everyRunIsReportedAsTheRunnerProducedIt() {
    Simulation created = service.create(SPEC);

    runHandedOver();

    List<RunSummary> expected = uninterrupted(RUNS);
    assertThat(service.summaries(created.id())).isEqualTo(expected);
    assertThat(service.summary(created.id(), 3)).contains(expected.get(2));
    assertThat(service.summary(created.id(), RUNS + 1)).isEmpty();
    assertThat(expected.getFirst().sample()).hasSize(50);
    // The clock moves on a second every time it is read: once before a run, and once after it.
    var timings = service.timings(created.id());
    assertThat(timings)
        .hasSize(RUNS)
        .containsKeys(1, RUNS)
        .allSatisfy((run, timing) -> assertThat(timing.took()).hasSeconds(1));
    // Runs complete one after the other.
    assertThat(timings.values())
        .extracting(RunTiming::completedAt)
        .isSorted()
        .doesNotHaveDuplicates();
    assertThat(service.timings(UUID.randomUUID())).isEmpty();
  }

  @Test
  void snapshotIsSavedEveryFewRunsAndAtTheEnd() {
    Simulation created = service.create(SPEC);

    runHandedOver();

    // Every 2 runs, and once more when the simulation finishes after run 5.
    assertThat(sessions.savedRuns()).containsExactly(2, 4, 5);
    String location = STORAGE.snapshotLocation(created.id());
    assertThat(sessions.saved()).containsOnlyKeys(location);
    // Only the newest snapshot is on record: it replaced the earlier ones in storage.
    assertThat(store.snapshotsOf(created.id()))
        .singleElement()
        .satisfies(snapshot -> {
          assertThat(snapshot.run()).isEqualTo(RUNS);
          assertThat(snapshot.location()).isEqualTo(location);
          assertThat(snapshot.particleCount()).isEqualTo(200);
        });
    assertThat(service.latestSnapshot(created.id())).isEqualTo(store.latest(created.id()));
  }

  @Test
  void snapshotIsNotSavedTwiceWhenTheLastRunIsDueForOne() {
    Simulation created = service.create(specWithRuns(4));

    runHandedOver();

    assertThat(sessions.savedRuns()).containsExactly(2, 4);
    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
  }

  @Test
  void invalidSettingsAreRejectedBeforeAnythingIsStored() {
    SimulationSpec moreSeedsThanParticles =
        new SimulationSpec(
            10,
            11,
            1,
            1,
            new DecaySpec.Identical(),
            ScalingSpec.from(ScalingParameters.defaults()),
            new SourceSpec.Fixed(1.0, 0.5),
            SelectionKind.ENERGY,
            1,
            4);

    assertThatIllegalArgumentException().isThrownBy(() -> service.create(moreSeedsThanParticles));

    assertThat(service.findAll()).isEmpty();
    assertThat(handedOver).isEmpty();
  }

  @Test
  void simulationsAreGivenPageByPage() {
    Simulation first = service.create(SPEC);
    Simulation second = service.create(SPEC);
    Simulation third = service.create(SPEC);
    service.stop(second.id());

    SimulationPage firstPage = service.page(1, 2, List.of());
    SimulationPage lastPage = service.page(2, 2, List.of());
    SimulationPage waiting = service.page(1, 2, List.of(SimulationStatus.QUEUED));

    assertThat(firstPage.items())
        .extracting(Simulation::id)
        .containsExactly(third.id(), second.id());
    assertThat(lastPage.items()).extracting(Simulation::id).containsExactly(first.id());
    assertThat(firstPage.total()).isEqualTo(3);
    assertThat(firstPage.pages()).isEqualTo(2);
    assertThat(lastPage.page()).isEqualTo(2);
    assertThat(waiting.items()).extracting(Simulation::id).containsExactly(third.id(), first.id());
    assertThat(waiting.total()).isEqualTo(2);
    assertThat(waiting.pages()).isEqualTo(1);
    assertThat(service.page(1, 2, List.of(SimulationStatus.FAILED)).pages()).isZero();
  }

  @Test
  void pageOutsideWhatMayBeAskedForIsRefused() {
    int tooMany = SimulationService.MAX_PAGE_SIZE + 1;

    assertThatIllegalArgumentException().isThrownBy(() -> service.page(0, 20, List.of()));
    assertThatIllegalArgumentException().isThrownBy(() -> service.page(1, 0, List.of()));
    assertThatIllegalArgumentException().isThrownBy(() -> service.page(1, tooMany, List.of()));
    assertThatIllegalArgumentException().isThrownBy(() -> new SimulationPage(List.of(), 0, 20, 0));
    assertThatIllegalArgumentException().isThrownBy(() -> new SimulationPage(List.of(), 1, 0, 0));
    assertThatIllegalArgumentException().isThrownBy(() -> new SimulationPage(List.of(), 1, 20, -1));
    // The furthest page that can be asked for does not overflow.
    assertThat(service.page(Integer.MAX_VALUE, SimulationService.MAX_PAGE_SIZE, List.of()).items())
        .isEmpty();
  }

  @Test
  void simulationsRunInTheOrderTheyWereCreated() {
    Simulation first = service.create(SPEC);
    Simulation second = service.create(SPEC);

    assertThat(service.findAll()).containsExactly(second, first);
    handedOver.remove().run();

    assertThat(stored(first.id()).status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(stored(second.id()).status()).isEqualTo(SimulationStatus.QUEUED);
  }

  @Test
  void waitingSimulationIsStoppedAtOnceAndNeverRuns() {
    Simulation created = service.create(SPEC);

    Optional<Simulation> stopped = service.stop(created.id());
    runHandedOver();

    assertThat(stopped).map(Simulation::status).contains(SimulationStatus.STOPPED);
    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.STOPPED);
    assertThat(sessions.opened()).isZero();
    assertThat(service.summaries(created.id())).isEmpty();
  }

  @Test
  void simulationIsCreatedWithTheNameItIsGivenAndCalledSomethingElseLater() {
    Simulation unnamed = service.create(SPEC);
    Simulation named = service.create(SPEC, Optional.of(" First try "));

    assertThat(unnamed.name()).isEmpty();
    assertThat(named.name()).contains("First try");
    assertThat(stored(named.id()).name()).contains("First try");

    Optional<Simulation> renamed = service.rename(named.id(), Optional.of("Second try"));

    assertThat(renamed).map(Simulation::name).contains(Optional.of("Second try"));
    assertThat(renamed.orElseThrow().updatedAt()).isAfter(named.updatedAt());
    assertThat(stored(named.id())).isEqualTo(renamed.orElseThrow());
    // Nothing else about it changed.
    assertThat(renamed.orElseThrow().status()).isEqualTo(SimulationStatus.QUEUED);
    assertThat(service.rename(named.id(), Optional.empty()))
        .map(Simulation::name)
        .contains(Optional.empty());
    assertThat(service.rename(UUID.randomUUID(), Optional.of("Nobody"))).isEmpty();
    assertThatIllegalArgumentException()
        .isThrownBy(() -> service.rename(named.id(), Optional.of("n".repeat(101))));
    assertThat(stored(named.id()).name()).isEmpty();
  }

  @Test
  void simulationRenamedWhileItRunsIsToldOfUnderItsNewNameFromThenOn() {
    Optional<String> before = Optional.of("Before");
    Optional<String> after = Optional.of("After");
    Simulation created = service.create(SPEC, before);
    List<Optional<String>> toldAs = new ArrayList<>();
    events.subscribe(
        new SimulationListener() {
          @Override
          public void onChanged(Simulation simulation) {
            toldAs.add(simulation.name());
          }

          @Override
          public void onRunCompleted(UUID simulationId, RunSummary summary, RunTiming timing) {
            // Only what is told of the simulation is looked at.
          }

          @Override
          public void onRemoved(UUID simulationId) {
            // Only what is told of the simulation is looked at.
          }
        });
    sessions.beforeRun(run -> {
      if (run == 3) {
        service.rename(created.id(), after);
      }
    });

    runHandedOver();

    // The simulation keeps running under the name it was given meanwhile, to its end: the
    // progress it stores does not put back the name it started with.
    Simulation finished = stored(created.id());
    assertThat(finished.status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(finished.completedRuns()).isEqualTo(RUNS);
    assertThat(finished.name()).isEqualTo(after);
    int renamedAt = toldAs.indexOf(after);
    assertThat(renamedAt).isPositive();
    assertThat(toldAs.subList(0, renamedAt)).containsOnly(before);
    assertThat(toldAs.subList(renamedAt, toldAs.size())).hasSizeGreaterThan(2).containsOnly(after);
  }

  @Test
  void runningSimulationStopsAfterItsCurrentRunAndSavesSnapshot() {
    Simulation created = service.create(SPEC);
    sessions.beforeRun(run -> {
      if (run == 3) {
        // Still running: the stop takes effect once run 3 has finished.
        assertThat(service.stop(created.id()))
            .map(Simulation::status)
            .contains(SimulationStatus.RUNNING);
      }
    });

    runHandedOver();

    Simulation stopped = stored(created.id());
    assertThat(stopped.status()).isEqualTo(SimulationStatus.STOPPED);
    assertThat(stopped.completedRuns()).isEqualTo(3);
    assertThat(service.summaries(created.id())).isEqualTo(uninterrupted(3));
    assertThat(sessions.savedRuns()).containsExactly(2, 3);
    assertThat(service.latestSnapshot(created.id())).map(SnapshotRecord::run).contains(3);
  }

  @Test
  void stopAskedDuringTheLastRunLeavesTheSimulationFinished() {
    Simulation created = service.create(SPEC);
    sessions.beforeRun(run -> {
      if (run == RUNS) {
        service.stop(created.id());
      }
    });

    runHandedOver();

    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
    // The request that came too late is forgotten: continued, the simulation runs on.
    sessions.beforeRun(_ -> {});
    service.resume(created.id(), OptionalInt.of(7));
    runHandedOver();
    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(stored(created.id()).completedRuns()).isEqualTo(7);
  }

  @Test
  void stopAskedDuringRunThatFailsIsForgottenWithTheFailure() {
    Simulation created = service.create(SPEC);
    sessions.beforeRun(run -> {
      if (run == 3) {
        service.stop(created.id());
        throw new IllegalStateException(CLUSTER_GONE);
      }
    });
    runHandedOver();
    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FAILED);
    sessions.beforeRun(_ -> {});

    service.resume(created.id(), OptionalInt.empty());
    runHandedOver();

    // Not stopped at once by the request made before it failed.
    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(stored(created.id()).completedRuns()).isEqualTo(RUNS);
  }

  @Test
  void stoppedSimulationContinuesWithTheSameResults() {
    Simulation created = service.create(SPEC);
    stopBeforeRun(created.id(), 4);
    runHandedOver();
    sessions.beforeRun(_ -> {});

    Optional<Simulation> resumed = service.resume(created.id(), OptionalInt.empty());

    assertThat(resumed).map(Simulation::status).contains(SimulationStatus.QUEUED);
    assertThat(resumed).map(Simulation::targetRuns).contains(RUNS);
    runHandedOver();
    Simulation finished = stored(created.id());
    assertThat(finished.status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(finished.completedRuns()).isEqualTo(RUNS);
    assertThat(service.summaries(created.id())).isEqualTo(uninterrupted(RUNS));
    assertThat(sessions.opened()).isEqualTo(2);
  }

  @Test
  void finishedSimulationContinuesToHigherTarget() {
    Simulation created = service.create(SPEC);
    runHandedOver();

    Optional<Simulation> resumed = service.resume(created.id(), OptionalInt.of(8));

    assertThat(resumed).map(Simulation::targetRuns).contains(8);
    runHandedOver();
    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(stored(created.id()).completedRuns()).isEqualTo(8);
    assertThat(service.summaries(created.id())).isEqualTo(uninterrupted(8));
    // Continued from the snapshot taken at run 5, then due at 6 and 8.
    assertThat(sessions.savedRuns()).containsExactly(2, 4, 5, 6, 8);
  }

  @Test
  void simulationWithNothingLeftToDoCannotBeContinued() {
    Simulation created = service.create(SPEC);
    runHandedOver();

    assertThatIllegalArgumentException()
        .isThrownBy(() -> service.resume(created.id(), OptionalInt.empty()))
        .withMessageContaining("5 runs already completed");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> service.resume(created.id(), OptionalInt.of(RUNS)));

    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(handedOver).isEmpty();
  }

  @Test
  void waitingAndRunningSimulationsCannotBeContinuedOrRemoved() {
    Simulation created = service.create(SPEC);

    assertThatIllegalStateException()
        .isThrownBy(() -> service.resume(created.id(), OptionalInt.of(9)))
        .withMessageContaining("QUEUED");
    assertThatIllegalStateException()
        .isThrownBy(() -> service.delete(created.id()))
        .withMessageContaining("stop it first");
    sessions.beforeRun(_ -> {
      assertThatIllegalStateException()
          .isThrownBy(() -> service.resume(created.id(), OptionalInt.empty()));
      assertThatIllegalStateException().isThrownBy(() -> service.delete(created.id()));
    });
    runHandedOver();

    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
  }

  @Test
  void endedSimulationCannotBeStopped() {
    Simulation created = service.create(SPEC);
    runHandedOver();

    assertThatIllegalStateException()
        .isThrownBy(() -> service.stop(created.id()))
        .withMessageContaining("FINISHED");
  }

  @Test
  void unknownSimulationIsReportedAsAbsent() {
    UUID unknown = UUID.randomUUID();

    assertThat(service.find(unknown)).isEmpty();
    assertThat(service.stop(unknown)).isEmpty();
    assertThat(service.resume(unknown, OptionalInt.empty())).isEmpty();
    assertThat(service.delete(unknown)).isFalse();
    assertThat(service.summaries(unknown)).isEmpty();
    assertThat(service.latestSnapshot(unknown)).isEmpty();
  }

  @Test
  void failureEndsTheSimulationAndKeepsWhatItReported() {
    Simulation created = service.create(SPEC);
    sessions.beforeRun(run -> {
      if (run == 3) {
        throw new IllegalStateException(CLUSTER_GONE);
      }
    });

    runHandedOver();

    Simulation failed = stored(created.id());
    assertThat(failed.status()).isEqualTo(SimulationStatus.FAILED);
    // What is stored says that it failed, not what the failure said: that is for the log.
    assertThat(failed.error()).contains(SimulationExecution.FAILED_UNEXPECTEDLY);
    assertThat(failed.completedRuns()).isEqualTo(2);
    assertThat(service.summaries(created.id())).isEqualTo(uninterrupted(2));
    assertThat(sessions.closed()).isEqualTo(1);
  }

  @Test
  void simulationThatCannotBeStartedIsNotLeftWaitingForWorkerThatIsGone() {
    UUID created = service.create(SPEC).id();
    // The database fails just as the worker looks the simulation up to start it.
    store.failNextFinds(1);

    runHandedOver();

    Simulation failed = stored(created);
    assertThat(failed.status()).isEqualTo(SimulationStatus.FAILED);
    assertThat(failed.error()).contains(SimulationExecution.FAILED_UNEXPECTEDLY);
    assertThat(sessions.opened()).isZero();
    // The database is back: it can be tried again, and runs from its first run.
    service.resume(created, OptionalInt.empty());
    runHandedOver();
    assertThat(statusOf(created)).isEqualTo(SimulationStatus.FINISHED);
    assertThat(service.summaries(created)).isEqualTo(uninterrupted(RUNS));
  }

  @Test
  void simulationWhoseStartCannotBeStoredIsNotLeftWaitingEither() {
    UUID created = service.create(SPEC).id();
    store.failNextUpdates(1);

    runHandedOver();

    assertThat(statusOf(created)).isEqualTo(SimulationStatus.FAILED);
    assertThat(sessions.opened()).isZero();
  }

  @Test
  void failureThatCannotBeStoredLeavesTheSimulationForTheNextStartOfTheServer() {
    UUID created = service.create(SPEC).id();
    // The database is down for the start and for the attempt to store that it failed.
    store.failNextFinds(2);

    // The worker survives, which it would not if the failure escaped it.
    runHandedOver();

    assertThat(statusOf(created)).isEqualTo(SimulationStatus.QUEUED);
    // When the server starts again, the simulation is put back in the queue.
    service.recover();
    runHandedOver();
    assertThat(statusOf(created)).isEqualTo(SimulationStatus.FINISHED);
  }

  @Test
  void failureDuringTheRunsThatCannotBeStoredDoesNotEscapeTheWorker() {
    UUID created = service.create(SPEC).id();
    sessions.beforeRun(run -> {
      if (run == 2) {
        // The run fails, and the database is down when that is to be stored.
        store.failNextFinds(1);
        throw new IllegalStateException(CLUSTER_GONE);
      }
    });

    runHandedOver();

    // Still stored as running; the next start of the server marks it as interrupted.
    assertThat(statusOf(created)).isEqualTo(SimulationStatus.RUNNING);
    service.recover();
    assertThat(statusOf(created)).isEqualTo(SimulationStatus.INTERRUPTED);
  }

  @Test
  void failedSimulationCanBeTriedAgainFromItsLastSnapshot() {
    Simulation created = service.create(SPEC);
    sessions.beforeRun(run -> {
      if (run == 4) {
        throw new IllegalStateException(CLUSTER_GONE);
      }
    });
    runHandedOver();
    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FAILED);
    // The cluster is back.
    sessions.beforeRun(_ -> {});

    Optional<Simulation> resumed = service.resume(created.id(), OptionalInt.empty());

    assertThat(resumed).map(Simulation::status).contains(SimulationStatus.QUEUED);
    assertThat(resumed).map(Simulation::error).contains(Optional.empty());
    runHandedOver();
    Simulation finished = stored(created.id());
    assertThat(finished.status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(finished.error()).isEmpty();
    assertThat(service.summaries(created.id())).isEqualTo(uninterrupted(RUNS));
  }

  @Test
  void failureToSaveTheLastSnapshotDoesNotEndTheSimulationForGood() {
    Simulation created = service.create(SPEC);
    sessions.beforeSave(completed -> {
      if (completed == RUNS) {
        throw new UncheckedIOException(new IOException("the storage cannot be reached"));
      }
    });
    runHandedOver();
    // Every run was done and stored, but the simulation could not be saved after the last one.
    Simulation failed = stored(created.id());
    assertThat(failed.status()).isEqualTo(SimulationStatus.FAILED);
    assertThat(failed.completedRuns()).isEqualTo(RUNS);
    assertThat(service.latestSnapshot(created.id())).map(SnapshotRecord::run).contains(4);
    // The storage is back.
    sessions.beforeSave(_ -> {});

    service.resume(created.id(), OptionalInt.empty());
    runHandedOver();

    // Run 5 was done again from the snapshot of run 4, and saved this time.
    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(service.summaries(created.id())).isEqualTo(uninterrupted(RUNS));
    assertThat(sessions.savedRuns()).containsExactly(2, 4, 5);
    assertThat(service.latestSnapshot(created.id())).map(SnapshotRecord::run).contains(RUNS);
  }

  @Test
  void failureToSaveSnapshotDuringTheRunsCanBeRecoveredFromToo() {
    Simulation created = service.create(SPEC);
    sessions.beforeSave(completed -> {
      if (completed == 4) {
        throw new UncheckedIOException(new IOException("the storage cannot be reached"));
      }
    });
    runHandedOver();
    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FAILED);
    assertThat(service.latestSnapshot(created.id())).map(SnapshotRecord::run).contains(2);
    sessions.beforeSave(_ -> {});

    service.resume(created.id(), OptionalInt.empty());
    runHandedOver();

    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(service.summaries(created.id())).isEqualTo(uninterrupted(RUNS));
    assertThat(sessions.savedRuns()).containsExactly(2, 4, 5);
  }

  @Test
  void storedErrorSaysNothingOfHowTheServerIsSetUp() {
    Simulation created = service.create(SPEC);
    String location = STORAGE.snapshotLocation(created.id());
    sessions.beforeSave(_ -> {
      throw new UncheckedIOException(
          "Could not save the snapshot at " + location, new IOException("connection refused"));
    });

    runHandedOver();

    Simulation failed = stored(created.id());
    assertThat(failed.status()).isEqualTo(SimulationStatus.FAILED);
    assertThat(failed.error()).contains(SimulationExecution.STORAGE_FAILED);
    assertThat(failed.error().orElseThrow())
        .doesNotContain("s3a://")
        .doesNotContain("beams")
        .doesNotContain("connection refused");
  }

  @Test
  void settingsThatAreNotValidAreNamedInTheStoredError() {
    // Stored with a number of partitions that is not allowed, as an old row might be.
    Simulation broken =
        Simulation.queued(
            UUID.randomUUID(), SimulationSpec.from(SPEC.toConfig(), 0), clock.instant());
    store.insert(broken);

    service.recover();
    runHandedOver();

    Simulation failed = stored(broken.id());
    assertThat(failed.status()).isEqualTo(SimulationStatus.FAILED);
    assertThat(failed.error().orElseThrow())
        .startsWith("The settings of the simulation are not valid")
        .contains("partitions");
    assertThat(sessions.opened()).isZero();
  }

  @Test
  void snapshotThatIsGoneIsReportedWithoutSayingWhereItWas() {
    Simulation created = service.create(SPEC);
    stopBeforeRun(created.id(), 2);
    runHandedOver();
    sessions.beforeRun(_ -> {});
    // The snapshot disappears from storage while the simulation is stopped.
    sessions.saved().clear();

    service.resume(created.id(), OptionalInt.empty());
    runHandedOver();

    Simulation failed = stored(created.id());
    assertThat(failed.status()).isEqualTo(SimulationStatus.FAILED);
    assertThat(failed.error()).contains("The snapshot to continue from is missing or incomplete");
    assertThat(failed.error().orElseThrow()).doesNotContain("s3a://");
  }

  @Test
  void failureAfterTheSimulationEndedDoesNotChangeItsStatus() {
    Simulation created = service.create(SPEC);
    sessions.makeClosingFail();

    runHandedOver();

    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(stored(created.id()).error()).isEmpty();
  }

  @Test
  void removingSimulationRemovesItsSummariesAndSnapshot() {
    Simulation created = service.create(SPEC);
    Simulation other = service.create(SPEC);
    runHandedOver();

    assertThat(service.delete(created.id())).isTrue();

    assertThat(service.findAll()).extracting(Simulation::id).containsExactly(other.id());
    assertThat(service.summaries(created.id())).isEmpty();
    assertThat(service.latestSnapshot(created.id())).isEmpty();
    assertThat(sessions.saved()).containsOnlyKeys(STORAGE.snapshotLocation(other.id()));
    assertThat(service.delete(created.id())).isFalse();
  }

  @Test
  void slowRemovalOfSnapshotDoesNotHoldUpOtherSimulations() {
    Simulation removed = service.create(SPEC);
    runHandedOver();
    Simulation waiting = service.create(SPEC);
    List<SimulationStatus> seenMeanwhile = new ArrayList<>();
    sessions.beforeDelete(() ->
        // On another thread, as a request for another simulation would be. It has to get through
        // while storage is still busy removing the snapshot.
        seenMeanwhile.add(
            CompletableFuture.supplyAsync(() -> service.stop(waiting.id()).orElseThrow().status())
                .orTimeout(10, TimeUnit.SECONDS)
                .join()));

    assertThat(service.delete(removed.id())).isTrue();

    assertThat(seenMeanwhile).containsExactly(SimulationStatus.STOPPED);
    assertThat(service.find(removed.id())).isEmpty();
  }

  @Test
  void simulationBeingRemovedCanNeitherBeContinuedNorRemovedAgain() {
    Simulation created = service.create(SPEC);
    runHandedOver();
    sessions.beforeDelete(() -> {
      assertThatIllegalStateException()
          .isThrownBy(() -> service.resume(created.id(), OptionalInt.of(9)))
          .withMessageContaining("being removed");
      assertThatIllegalStateException()
          .isThrownBy(() -> service.delete(created.id()))
          .withMessageContaining("already being removed");
    });

    assertThat(service.delete(created.id())).isTrue();

    assertThat(service.find(created.id())).isEmpty();
    assertThat(handedOver).isEmpty();
  }

  @Test
  void removalThatFailsLeavesTheSimulationToBeRemovedLater() {
    Simulation created = service.create(SPEC);
    runHandedOver();
    sessions.makeDeletingFail();

    assertThatThrownBy(() -> service.delete(created.id())).isInstanceOf(UncheckedIOException.class);

    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(service.summaries(created.id())).hasSize(RUNS);
    sessions.makeDeletingWork();
    // Nothing is left marked as being removed, so it can be tried again, or continued.
    assertThat(service.delete(created.id())).isTrue();
  }

  @Test
  void simulationHandedOverTwiceRunsOnce() {
    Simulation created = service.create(SPEC);
    service.stop(created.id());
    service.resume(created.id(), OptionalInt.empty());
    assertThat(handedOver).hasSize(2);

    runHandedOver();

    assertThat(sessions.opened()).isEqualTo(1);
    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
  }

  @Test
  void restartMarksRunningSimulationsInterrupted() {
    UUID interrupted = running(2).id();

    service.recover();
    runHandedOver();

    // Nothing continues an interrupted simulation until it is asked for.
    assertThat(statusOf(interrupted)).isEqualTo(SimulationStatus.INTERRUPTED);
    assertThat(stored(interrupted).completedRuns()).isEqualTo(2);
    assertThat(sessions.opened()).isZero();
  }

  @Test
  void restartKeepsTheQueueInItsOrder() {
    service.create(SPEC);
    service.create(SPEC);
    // As after a restart: the simulations are stored as waiting, and no worker knows of them.
    handedOver.clear();

    service.recover();

    assertThat(handedOver).hasSize(2);
    handedOver.remove().run();
    // Listed newest first: the one created first has run, the other is still waiting.
    assertThat(service.findAll())
        .extracting(Simulation::status)
        .containsExactly(SimulationStatus.QUEUED, SimulationStatus.FINISHED);
    runHandedOver();
    assertThat(service.findAll())
        .extracting(Simulation::status)
        .containsExactly(SimulationStatus.FINISHED, SimulationStatus.FINISHED);
  }

  @Test
  void interruptedSimulationWithoutSnapshotStartsAgainFromItsFirstRun() {
    Simulation interrupted = running(1);
    service.recover();

    service.resume(interrupted.id(), OptionalInt.empty());
    runHandedOver();

    assertThat(stored(interrupted.id()).status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(service.summaries(interrupted.id())).isEqualTo(uninterrupted(RUNS));
  }

  @Test
  void interruptedSimulationRepeatsTheRunsAfterItsSnapshot() {
    Simulation created = service.create(SPEC);
    stopBeforeRun(created.id(), 2);
    runHandedOver();
    sessions.beforeRun(_ -> {});
    // As if the server had been cut off two runs after the snapshot taken at run 2.
    interruptAt(created.id(), 4);

    service.resume(created.id(), OptionalInt.empty());
    handedOver.remove().run();

    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(service.summaries(created.id())).isEqualTo(uninterrupted(RUNS));
    assertThat(sessions.savedRuns()).containsExactly(2, 4, 5);
  }

  /** Stores the simulation as if the server had been cut off after it completed that many runs. */
  private void interruptAt(UUID id, int completedRuns) {
    Simulation current = stored(id);
    store.update(
        new Simulation(
            current.id(),
            current.spec(),
            SimulationStatus.INTERRUPTED,
            completedRuns,
            current.targetRuns(),
            Optional.empty(),
            current.createdAt(),
            current.updatedAt()));
  }

  @Test
  void simulationCutOffAfterItsLastRunButBeforeItsLastSnapshotCanBeFinished() {
    Simulation created = service.create(SPEC);
    stopBeforeRun(created.id(), 4);
    runHandedOver();
    sessions.beforeRun(_ -> {});
    // The last run was stored, but the server went down before the snapshot of it was saved
    // and before the simulation was marked as finished. The newest snapshot is that of run 4.
    interruptAt(created.id(), RUNS);

    Optional<Simulation> resumed = service.resume(created.id(), OptionalInt.empty());

    assertThat(resumed).map(Simulation::status).contains(SimulationStatus.QUEUED);
    runHandedOver();
    Simulation finished = stored(created.id());
    assertThat(finished.status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(finished.completedRuns()).isEqualTo(RUNS);
    // Run 5 was done again from the snapshot of run 4, with the same result, and saved this time.
    assertThat(service.summaries(created.id())).isEqualTo(uninterrupted(RUNS));
    assertThat(sessions.savedRuns()).containsExactly(2, 4, 5);
  }

  @Test
  void simulationCutOffAfterItsLastSnapshotIsFinishedWithoutRunningAnything() {
    Simulation created = service.create(SPEC);
    runHandedOver();
    // Everything was done and saved; only marking it as finished was missed.
    interruptAt(created.id(), RUNS);
    List<Integer> runsStarted = new ArrayList<>();
    sessions.beforeRun(runsStarted::add);

    service.resume(created.id(), OptionalInt.empty());
    runHandedOver();

    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.FINISHED);
    assertThat(runsStarted).isEmpty();
    assertThat(sessions.savedRuns()).containsExactly(2, 4, 5);
    assertThat(service.summaries(created.id())).isEqualTo(uninterrupted(RUNS));
  }

  @Test
  void interruptedSimulationCannotBeContinuedToTargetBelowWhatItCompleted() {
    Simulation created = service.create(SPEC);
    runHandedOver();
    interruptAt(created.id(), RUNS);

    assertThatIllegalArgumentException()
        .isThrownBy(() -> service.resume(created.id(), OptionalInt.of(RUNS - 1)))
        .withMessageContaining("at least the 5 runs already completed");

    assertThat(stored(created.id()).status()).isEqualTo(SimulationStatus.INTERRUPTED);
    assertThat(handedOver).isEmpty();
  }

  @Test
  void shuttingDownPausesRunningSimulationsAndLeavesTheQueueAlone() {
    sessions.beforeRun(run -> {
      if (run == 3) {
        service.shutDown();
      }
    });
    UUID running = service.create(SPEC).id();
    UUID waiting = service.create(SPEC).id();

    runHandedOver();

    assertThat(List.of(statusOf(running), statusOf(waiting)))
        .containsExactly(SimulationStatus.INTERRUPTED, SimulationStatus.QUEUED);
    assertThat(stored(running).completedRuns()).isEqualTo(3);
    assertThat(service.latestSnapshot(running)).map(SnapshotRecord::run).contains(3);
    assertThat(sessions.opened()).isEqualTo(1);
  }

  @Test
  void runCutShortByShuttingDownIsNotFailure() {
    Simulation created = service.create(SPEC);
    sessions.beforeRun(run -> {
      if (run == 2) {
        service.shutDown();
        throw new IllegalStateException("the job was cancelled");
      }
    });

    runHandedOver();

    Simulation interrupted = stored(created.id());
    assertThat(interrupted.status()).isEqualTo(SimulationStatus.INTERRUPTED);
    assertThat(interrupted.error()).isEmpty();
    assertThat(interrupted.completedRuns()).isEqualTo(1);
  }

  /** Writes down what a listener is told, one line per event. */
  private static SimulationListener recordingInto(List<String> told) {
    return new SimulationListener() {
      @Override
      public void onChanged(Simulation simulation) {
        told.add(simulation.status() + " " + simulation.completedRuns());
      }

      @Override
      public void onRunCompleted(UUID simulationId, RunSummary summary, RunTiming timing) {
        told.add("run " + summary.run());
      }

      @Override
      public void onRemoved(UUID simulationId) {
        told.add("removed");
      }
    };
  }

  @Test
  void listenersAreToldEverythingInTheOrderItHappens() {
    List<String> told = new ArrayList<>();
    events.subscribe(recordingInto(told));

    Simulation created = service.create(specWithRuns(2));
    runHandedOver();
    service.resume(created.id(), OptionalInt.of(3));
    service.stop(created.id());
    service.delete(created.id());

    assertThat(told)
        .containsExactly(
            "QUEUED 0",
            "RUNNING 0",
            "RUNNING 0",
            "run 1",
            "RUNNING 1",
            "run 2",
            "RUNNING 2",
            "FINISHED 2",
            "QUEUED 2",
            "STOPPED 2",
            "removed");
  }

  @Test
  void removingSimulationThatIsNotThereIsNotReported() {
    List<String> told = new ArrayList<>();
    events.subscribe(recordingInto(told));

    service.delete(UUID.randomUUID());

    assertThat(told).isEmpty();
  }

  @Test
  void listenerThatFailsDisturbsNeitherTheSimulationNorOtherListeners() {
    List<String> told = new ArrayList<>();
    events.subscribe(
        new SimulationListener() {
          @Override
          public void onChanged(Simulation simulation) {
            throw new IllegalStateException("the listener is broken");
          }

          @Override
          public void onRunCompleted(UUID simulationId, RunSummary summary, RunTiming timing) {
            throw new IllegalStateException("the listener is broken");
          }

          @Override
          public void onRemoved(UUID simulationId) {
            throw new IllegalStateException("the listener is broken");
          }
        });
    events.subscribe(recordingInto(told));

    Simulation created = service.create(SPEC);
    runHandedOver();
    service.delete(created.id());

    assertThat(told).contains("run 5", "FINISHED 5", "removed");
    assertThat(service.find(created.id())).isEmpty();
    assertThatNullPointerException().isThrownBy(() -> events.subscribe(null));
  }

  @Test
  void everyPartMustBePresent() {
    assertThatNullPointerException()
        .isThrownBy(() ->
            new SimulationService(
                null, store, store, sessions, SETTINGS, STORAGE, clock, events, handedOver::add));
    assertThatNullPointerException()
        .isThrownBy(() ->
            new SimulationService(
                store, store, store, sessions, null, STORAGE, clock, events, handedOver::add));
    assertThatNullPointerException()
        .isThrownBy(() ->
            new SimulationService(
                store, store, store, sessions, SETTINGS, STORAGE, clock, events, null));
  }

  private static SimulationSpec specWithRuns(int runs) {
    return SimulationSpec.from(
        SimulationConfig.builder().beamSize(200).numberOfSeeds(40).runs(runs).seed(7).build(), 4);
  }

  /** Makes the simulation be asked to stop just before the given run starts. */
  private void stopBeforeRun(UUID id, int run) {
    sessions.beforeRun(next -> {
      if (next == run) {
        service.stop(id);
      }
    });
  }

  /** Stores a simulation as if the server had stopped while it was running. */
  private Simulation running(int completedRuns) {
    Simulation simulation =
        Simulation.queued(UUID.randomUUID(), SPEC, clock.instant())
            .withStatus(SimulationStatus.RUNNING, clock.instant())
            .withCompletedRuns(completedRuns, clock.instant());
    store.insert(simulation);
    return simulation;
  }
}
