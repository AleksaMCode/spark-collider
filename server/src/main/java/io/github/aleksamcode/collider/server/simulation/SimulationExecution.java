package io.github.aleksamcode.collider.server.simulation;

import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.server.config.SimulationSettings;
import io.github.aleksamcode.collider.server.config.StorageSettings;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Lock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs one simulation from the moment its turn comes until it finishes, is stopped or fails.
 *
 * <p>While a simulation is running, this is the only place that changes what is stored about it.
 * Its first and last status changes are made while holding the lock it shares with {@link
 * SimulationService}, so the two never act on a status the other is about to change.
 */
final class SimulationExecution {

  private static final Logger LOG = LoggerFactory.getLogger(SimulationExecution.class);

  /** The run of the last snapshot when there is none. */
  private static final int NOT_SAVED = -1;

  private final SimulationRepository simulations;
  private final RunSummaryRepository summaries;
  private final SnapshotRepository snapshots;
  private final BeamSessions sessions;
  private final SimulationSettings settings;
  private final StorageSettings storage;
  private final InstantSource clock;
  private final Lock lock;

  /** The running simulations that were asked to stop after their current run. */
  private final Set<UUID> stopRequests = ConcurrentHashMap.newKeySet();

  private final AtomicBoolean shuttingDown = new AtomicBoolean();

  SimulationExecution(
      SimulationRepository simulations,
      RunSummaryRepository summaries,
      SnapshotRepository snapshots,
      BeamSessions sessions,
      SimulationSettings settings,
      StorageSettings storage,
      InstantSource clock,
      Lock lock) {
    this.simulations = simulations;
    this.summaries = summaries;
    this.snapshots = snapshots;
    this.sessions = sessions;
    this.settings = settings;
    this.storage = storage;
    this.clock = clock;
    this.lock = lock;
  }

  /** Asks a running simulation to stop once its current run has finished. */
  void requestStop(UUID id) {
    stopRequests.add(id);
  }

  /** Makes every running simulation pause after its current run, to be continued later. */
  void shutDown() {
    shuttingDown.set(true);
  }

  /**
   * Marks the simulations stored as running as interrupted. Called when the server starts, when
   * nothing is running yet: whatever is stored as running was cut off when the server stopped.
   */
  void interruptAbandoned() {
    lock.lock();
    try {
      for (Simulation abandoned : simulations.findByStatus(SimulationStatus.RUNNING)) {
        LOG.warn("Simulation {} was running when the server stopped", abandoned.id());
        store(abandoned.withStatus(SimulationStatus.INTERRUPTED, now()));
      }
    } finally {
      lock.unlock();
    }
  }

  /**
   * Runs a simulation that is waiting for its turn. Nothing happens if it is no longer waiting,
   * because it was stopped or removed in the meantime, or if the server is shutting down.
   */
  // Whatever goes wrong while a simulation runs has to end up as its stored status, not as the
  // death of a worker thread.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  void run(UUID id) {
    Optional<Simulation> started = start(id);
    if (started.isEmpty()) {
      return;
    }
    try {
      advance(started.get());
    } catch (RuntimeException e) {
      abandon(id, e);
    } finally {
      stopRequests.remove(id);
    }
  }

  private Optional<Simulation> start(UUID id) {
    lock.lock();
    try {
      if (shuttingDown.get()) {
        return Optional.empty();
      }
      Optional<Simulation> running =
          simulations
              .find(id)
              .filter(simulation -> simulation.status() == SimulationStatus.QUEUED)
              .map(simulation -> simulation.withStatus(SimulationStatus.RUNNING, clock.instant()));
      running.ifPresent(simulations::update);
      return running;
    } finally {
      lock.unlock();
    }
  }

  private void advance(Simulation started) {
    UUID id = started.id();
    Optional<String> snapshot = snapshots.latest(id).map(SnapshotRecord::location);
    try (BeamSession session =
        sessions.open(
            started.spec().toConfig(),
            settings.summaryOptions(),
            started.spec().partitions(),
            snapshot)) {
      int savedRun = snapshot.isPresent() ? session.completedRuns() : NOT_SAVED;
      // A simulation continues from its snapshot, which may be older than the last run it
      // reported before it was interrupted. Those runs are done again, with the same results.
      Simulation simulation = store(started.withCompletedRuns(session.completedRuns(), now()));
      LOG.info(
          "Simulation {} runs from run {} to run {}",
          id,
          simulation.completedRuns() + 1,
          simulation.targetRuns());

      while (simulation.completedRuns() < simulation.targetRuns() && !mustPause(id)) {
        RunSummary summary = session.runOnce();
        summaries.save(id, summary);
        simulation = store(simulation.withCompletedRuns(summary.run(), now()));
        if (summary.run() % settings.snapshotEveryRuns() == 0) {
          save(session, id);
          savedRun = summary.run();
        }
      }

      if (savedRun != session.completedRuns()) {
        save(session, id);
      }
      finish(simulation);
    }
  }

  private boolean mustPause(UUID id) {
    return shuttingDown.get() || stopRequests.contains(id);
  }

  private void save(BeamSession session, UUID id) {
    String location = storage.snapshotLocation(id);
    session.save(location);
    int run = session.completedRuns();
    snapshots.save(new SnapshotRecord(id, run, location, session.beamSize(), now()));
    // The new snapshot replaced the earlier one in storage, so its record goes too.
    snapshots.deleteBefore(id, run);
  }

  private void finish(Simulation simulation) {
    lock.lock();
    try {
      SimulationStatus end;
      if (simulation.completedRuns() >= simulation.targetRuns()) {
        end = SimulationStatus.FINISHED;
      } else if (stopRequests.remove(simulation.id())) {
        end = SimulationStatus.STOPPED;
      } else {
        end = SimulationStatus.INTERRUPTED;
      }
      store(simulation.withStatus(end, now()));
      LOG.info(
          "Simulation {} is {} after {} runs", simulation.id(), end, simulation.completedRuns());
    } finally {
      lock.unlock();
    }
  }

  /** Records that a running simulation ended with an error. */
  private void abandon(UUID id, RuntimeException failure) {
    lock.lock();
    try {
      Optional<Simulation> running =
          simulations
              .find(id)
              .filter(simulation -> simulation.status() == SimulationStatus.RUNNING);
      if (running.isEmpty()) {
        LOG.error("Simulation {} failed after it had ended", id, failure);
      } else if (shuttingDown.get()) {
        // Shutting down cuts a run short; that is not the simulation's fault.
        LOG.warn("Simulation {} was interrupted by the server shutting down", id, failure);
        store(running.get().withStatus(SimulationStatus.INTERRUPTED, now()));
      } else {
        LOG.error("Simulation {} failed", id, failure);
        store(running.get().failed(describe(failure), now()));
      }
    } finally {
      lock.unlock();
    }
  }

  private static String describe(RuntimeException failure) {
    String message = failure.getMessage();
    return message == null ? failure.getClass().getSimpleName() : message;
  }

  private Simulation store(Simulation simulation) {
    simulations.update(simulation);
    return simulation;
  }

  private Instant now() {
    return clock.instant();
  }
}
