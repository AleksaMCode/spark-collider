package io.github.aleksamcode.collider.server.simulation;

import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.config.SimulationSettings;
import io.github.aleksamcode.collider.server.config.StorageSettings;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs one simulation from the moment its turn comes until it finishes, is stopped or fails.
 *
 * <p>While a simulation is running, this is the only place that changes what is stored about it.
 * Its first and last status changes are made while holding a lock that it lends to {@link
 * SimulationService}, so the two never act on a status the other is about to change.
 */
final class SimulationExecution {

  private static final Logger LOG = LoggerFactory.getLogger(SimulationExecution.class);

  static final String STORAGE_FAILED =
      "The storage for snapshots could not be read or written. The cause is in the server log.";

  static final String FAILED_UNEXPECTEDLY =
      "The simulation failed unexpectedly. The cause is in the server log.";

  /** The run of the last snapshot when there is none. */
  private static final int NOT_SAVED = -1;

  private final SimulationRepository simulations;
  private final RunSummaryRepository summaries;
  private final SnapshotRepository snapshots;
  private final BeamSessions sessions;
  private final SimulationSettings settings;
  private final StorageSettings storage;
  private final InstantSource clock;
  private final SimulationEvents events;
  private final Lock lock = new ReentrantLock();

  private final PauseRequests pauses = new PauseRequests();

  SimulationExecution(
      SimulationRepository simulations,
      RunSummaryRepository summaries,
      SnapshotRepository snapshots,
      BeamSessions sessions,
      SimulationSettings settings,
      StorageSettings storage,
      InstantSource clock,
      SimulationEvents events) {
    this.simulations = simulations;
    this.summaries = summaries;
    this.snapshots = snapshots;
    this.sessions = sessions;
    this.settings = settings;
    this.storage = storage;
    this.clock = clock;
    this.events = events;
  }

  /**
   * Does something that reads the status of a simulation and acts on it, without the status
   * changing in between.
   */
  <T> T locked(Supplier<T> action) {
    lock.lock();
    try {
      return action.get();
    } finally {
      lock.unlock();
    }
  }

  /** Asks a running simulation to stop once its current run has finished. */
  void requestStop(UUID id) {
    pauses.stop(id);
  }

  /** Makes every running simulation pause after its current run, to be continued later. */
  void shutDown() {
    pauses.shutDown();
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
        store(abandoned.withStatus(SimulationStatus.INTERRUPTED, clock.instant()));
      }
    } finally {
      lock.unlock();
    }
  }

  /**
   * Runs a simulation that is waiting for its turn. Nothing happens if it is no longer waiting,
   * because it was stopped or removed in the meantime, or if the server is shutting down.
   */
  // Whatever goes wrong with a simulation, from the moment a worker takes it, has to end up as
  // its stored status, not as the death of a worker thread.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  void run(UUID id) {
    // Set once this attempt has stored how it ended. From then on the simulation is no longer
    // this attempt's: it may already have been continued by another worker.
    AtomicBoolean ended = new AtomicBoolean();
    try {
      // Starting is inside the handling too: if it fails, no worker holds the simulation any
      // more, and it must not be left looking as if it were still waiting for one.
      Optional<Simulation> started = start(id);
      if (started.isPresent()) {
        advance(started.get(), ended);
      }
    } catch (RuntimeException e) {
      if (ended.get()) {
        // Closing the beam session failed after the end was stored. The status of the
        // simulation, and any request to stop it, belong to whoever has it now.
        LOG.error("Simulation {} failed after its attempt had ended", id, e);
      } else {
        recordFailure(id, e);
      }
    }
    // A request to stop is not cleared here. That is done where the status of this attempt is
    // stored, under the lock. By the time this line is reached the simulation may have been
    // continued by another worker and asked to stop again, and that request is not ours to clear.
  }

  /**
   * Stores that a simulation ended with an error. If that cannot be stored either, which is what
   * happens when the database is the problem, the failure is logged and the simulation keeps the
   * status it has: the next start of the server puts one that is waiting back in the queue, and
   * marks one that is running as interrupted.
   */
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private void recordFailure(UUID id, RuntimeException failure) {
    try {
      abandon(id, failure);
    } catch (RuntimeException e) {
      e.addSuppressed(failure);
      LOG.error("Simulation {} failed, and that could not be stored", id, e);
    }
  }

  private Optional<Simulation> start(UUID id) {
    lock.lock();
    try {
      if (pauses.isShuttingDown()) {
        return Optional.empty();
      }
      Optional<Simulation> running =
          simulations
              .find(id)
              .filter(simulation -> simulation.status() == SimulationStatus.QUEUED)
              .map(simulation -> simulation.withStatus(SimulationStatus.RUNNING, clock.instant()));
      running.ifPresent(this::store);
      return running;
    } finally {
      lock.unlock();
    }
  }

  private void advance(Simulation started, AtomicBoolean ended) {
    UUID id = started.id();
    SimulationConfig config = configOf(started.spec());
    Optional<String> snapshot = snapshots.latest(id).map(SnapshotRecord::location);
    try (BeamSession session = open(config, started.spec().partitions(), snapshot)) {
      int savedRun = snapshot.isPresent() ? session.completedRuns() : NOT_SAVED;
      // A simulation continues from its snapshot, which may be older than the last run it
      // reported before it was interrupted. Those runs are done again, with the same results.
      Simulation simulation =
          store(started.withCompletedRuns(session.completedRuns(), clock.instant()));
      LOG.info(
          "Simulation {} runs from run {} to run {}",
          id,
          simulation.completedRuns() + 1,
          simulation.targetRuns());

      while (simulation.completedRuns() < simulation.targetRuns() && !mustPause(id)) {
        Instant begun = clock.instant();
        RunSummary summary = session.runOnce();
        RunTiming timing = RunTiming.between(begun, clock.instant());
        summaries.save(id, summary, timing);
        events.runCompleted(id, summary, timing);
        simulation = store(simulation.withCompletedRuns(summary.run(), clock.instant()));
        if (summary.run() % settings.snapshotEveryRuns() == 0) {
          save(session, id);
          savedRun = summary.run();
        }
      }

      if (savedRun != session.completedRuns()) {
        save(session, id);
      }
      finish(simulation, ended);
    }
  }

  private static SimulationConfig configOf(SimulationSpec spec) {
    try {
      return spec.toConfig();
    } catch (IllegalArgumentException e) {
      // The message names a setting and its value, which the caller gave in the first place.
      throw new DescribedFailure(
          "The settings of the simulation are not valid: " + e.getMessage(), e);
    }
  }

  private BeamSession open(SimulationConfig config, int partitions, Optional<String> snapshot) {
    try {
      return sessions.open(config, settings.summaryOptions(), partitions, snapshot);
    } catch (IllegalArgumentException e) {
      if (snapshot.isEmpty()) {
        throw e;
      }
      throw new DescribedFailure("The snapshot to continue from is missing or incomplete", e);
    }
  }

  private boolean mustPause(UUID id) {
    return pauses.mustPause(id);
  }

  private void save(BeamSession session, UUID id) {
    String location = storage.snapshotLocation(id);
    session.save(location);
    int run = session.completedRuns();
    snapshots.save(new SnapshotRecord(id, run, location, session.beamSize(), clock.instant()));
    // The new snapshot replaced the earlier one in storage, so its record goes too.
    snapshots.deleteBefore(id, run);
    // Told of as it is on record now, which is what anyone who asks for it is given.
    snapshots.latest(id).ifPresent(saved -> events.snapshotSaved(id, saved));
  }

  private void finish(Simulation simulation, AtomicBoolean ended) {
    lock.lock();
    try {
      // Cleared however the attempt ends, also when the simulation finished before the request
      // took effect: left behind, it would stop the simulation as soon as it is continued.
      boolean askedToStop = pauses.forgetStop(simulation.id());
      SimulationStatus end;
      if (simulation.completedRuns() >= simulation.targetRuns()) {
        end = SimulationStatus.FINISHED;
      } else if (askedToStop) {
        end = SimulationStatus.STOPPED;
      } else {
        end = SimulationStatus.INTERRUPTED;
      }
      store(simulation.withStatus(end, clock.instant()));
      // Under the lock, so that it is set before anyone can continue the simulation.
      ended.set(true);
      LOG.info(
          "Simulation {} is {} after {} runs", simulation.id(), end, simulation.completedRuns());
    } finally {
      lock.unlock();
    }
  }

  /**
   * Records that a simulation a worker had taken ended with an error. It is running, or still
   * waiting if the error came while it was being started. Only called for an attempt that has not
   * stored its end yet, so the simulation is still that attempt's.
   */
  private void abandon(UUID id, RuntimeException failure) {
    lock.lock();
    try {
      // First, so that it is cleared even if the database cannot be reached below: a request
      // left behind would stop the simulation as soon as it is continued.
      pauses.forgetStop(id);
      Optional<Simulation> taken =
          simulations.find(id).filter(simulation -> simulation.status().isActive());
      if (taken.isEmpty()) {
        LOG.error("Simulation {} failed after it had ended", id, failure);
      } else if (!pauses.isShuttingDown()) {
        LOG.error("Simulation {} failed", id, failure);
        store(taken.get().failed(describe(failure), clock.instant()));
      } else if (taken.get().status() == SimulationStatus.RUNNING) {
        // Shutting down cuts a run short; that is not the simulation's fault.
        LOG.warn("Simulation {} was interrupted by the server shutting down", id, failure);
        store(taken.get().withStatus(SimulationStatus.INTERRUPTED, clock.instant()));
      } else {
        // It never started, so it keeps its place in the queue for the next start of the server.
        LOG.warn("Simulation {} could not be started while the server shut down", id, failure);
      }
    } finally {
      lock.unlock();
    }
  }

  /**
   * What is stored with a failed simulation, and shown to whoever asks for it through the API. The
   * message of the failure itself is not used: it is written for the log, and can name files,
   * addresses and classes. The log has the whole failure, with the id of the simulation.
   */
  private static String describe(RuntimeException failure) {
    return switch (failure) {
      case DescribedFailure described -> described.description();
      case UncheckedIOException _ -> STORAGE_FAILED;
      default -> FAILED_UNEXPECTEDLY;
    };
  }

  /**
   * Calls a simulation something else, or nothing, and tells of it. Under the lock, so that it does
   * not fall between a simulation being read and being stored as started or ended.
   *
   * @return the simulation, or nothing if there is no such simulation
   * @throws IllegalArgumentException if the name is longer than a name may be
   */
  Optional<Simulation> rename(UUID id, Optional<String> name) {
    return locked(() ->
        simulations
            .find(id)
            .map(found -> found.renamed(name, clock.instant()))
            // Gone between being found and being renamed: then there is nothing to rename.
            .filter(renamed -> simulations.rename(id, renamed.name(), renamed.updatedAt()))
            .map(renamed -> {
              events.changed(renamed);
              return renamed;
            }));
  }

  /**
   * Stores how far a simulation is and tells of it. Under the lock, as a rename is: each of the two
   * reads the simulation and then tells of what it read, and whoever read first must tell first.
   * Otherwise the last thing told could be the name the simulation had, or a number of runs it has
   * long passed, and stay on screen.
   */
  private Simulation store(Simulation simulation) {
    lock.lock();
    try {
      simulations.update(simulation);
      // What is stored here is how far the simulation is. Its name is not: it can be changed by
      // someone else while the simulation runs, and what is told of here carries the name it has
      // now, not the one it had when it started.
      Simulation current = simulation.withName(simulations.nameOf(simulation.id()));
      events.changed(current);
      return current;
    } finally {
      lock.unlock();
    }
  }
}
