package io.github.aleksamcode.collider.server.simulation;

import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.server.config.SimulationSettings;
import io.github.aleksamcode.collider.server.config.StorageSettings;
import java.time.InstantSource;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * Everything that can be done with simulations: creating them, following them, stopping and
 * continuing them, and removing them.
 *
 * <p>A new simulation waits in a queue, in the order the simulations were created, until a worker
 * is free to run it. The queue is the set of simulations stored as {@link SimulationStatus#QUEUED},
 * so it survives a restart of the server: {@link #recover()} hands the waiting simulations to the
 * workers again.
 *
 * <p>The service is safe to use from many threads.
 */
public final class SimulationService {

  /** The most simulations a page may hold. */
  public static final int MAX_PAGE_SIZE = 100;

  private final SimulationRepository simulations;
  private final RunSummaryRepository summaries;
  private final SnapshotRepository snapshots;
  private final BeamSessions sessions;
  private final StorageSettings storage;
  private final InstantSource clock;
  private final SimulationEvents events;
  private final Executor workers;
  private final SimulationExecution execution;
  private final Removals removals = new Removals();

  /**
   * Creates the service.
   *
   * @param events is told about every change to a simulation
   * @param workers runs the simulations handed to it, as many at a time as it has threads
   */
  public SimulationService(
      SimulationRepository simulations,
      RunSummaryRepository summaries,
      SnapshotRepository snapshots,
      BeamSessions sessions,
      SimulationSettings settings,
      StorageSettings storage,
      InstantSource clock,
      SimulationEvents events,
      Executor workers) {
    this.simulations = Objects.requireNonNull(simulations, "simulations");
    this.summaries = Objects.requireNonNull(summaries, "summaries");
    this.snapshots = Objects.requireNonNull(snapshots, "snapshots");
    this.sessions = Objects.requireNonNull(sessions, "sessions");
    this.storage = Objects.requireNonNull(storage, "storage");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.events = Objects.requireNonNull(events, "events");
    this.workers = Objects.requireNonNull(workers, "workers");
    this.execution =
        new SimulationExecution(
            simulations,
            summaries,
            snapshots,
            sessions,
            Objects.requireNonNull(settings, "settings"),
            storage,
            clock,
            events);
  }

  /**
   * Picks up where the server left off, and is called once when it starts. Simulations that were
   * running when the server stopped become {@link SimulationStatus#INTERRUPTED}, to be continued
   * when asked. Simulations that were waiting keep their place in the queue.
   */
  public void recover() {
    execution.interruptAbandoned();
    simulations.findByStatus(SimulationStatus.QUEUED).forEach(waiting -> submit(waiting.id()));
  }

  /**
   * Creates a simulation without a name, and puts it in the queue.
   *
   * @throws IllegalArgumentException if the settings rule each other out
   */
  public Simulation create(SimulationSpec spec) {
    return create(spec, Optional.empty());
  }

  /**
   * Creates a simulation, and puts it in the queue.
   *
   * @param name what to call it, if anything
   * @throws IllegalArgumentException if the settings rule each other out, or the name is longer
   *     than a name may be
   */
  public Simulation create(SimulationSpec spec, Optional<String> name) {
    // Building the configuration checks every value, before anything is stored.
    spec.toConfig();
    Simulation simulation =
        Simulation.queued(UUID.randomUUID(), spec, clock.instant()).withName(name);
    simulations.insert(simulation);
    events.changed(simulation);
    submit(simulation.id());
    return simulation;
  }

  /**
   * Calls a simulation something else, or nothing. That can be done whatever the simulation is
   * doing, also while it runs.
   *
   * @param name what to call it from now on; empty to take its name away
   * @return the simulation, or nothing if there is no such simulation
   * @throws IllegalArgumentException if the name is longer than a name may be
   */
  public Optional<Simulation> rename(UUID id, Optional<String> name) {
    return execution.rename(id, name);
  }

  /** Finds a simulation by its id. */
  public Optional<Simulation> find(UUID id) {
    return simulations.find(id);
  }

  /** All simulations, the newest first. */
  public List<Simulation> findAll() {
    return simulations.findAll();
  }

  /**
   * One page of the simulations, the newest first.
   *
   * @param page the number of the page, starting at 1
   * @param size how many simulations a page holds, from 1 to {@link #MAX_PAGE_SIZE}
   * @param statuses the statuses to look in; empty for every status
   * @throws IllegalArgumentException if the page or the size is outside its range
   */
  public SimulationPage page(int page, int size, List<SimulationStatus> statuses) {
    if (page < 1) {
      throw new IllegalArgumentException("page must be at least 1 but was " + page);
    }
    if (size < 1 || size > MAX_PAGE_SIZE) {
      throw new IllegalArgumentException(
          "size must be from 1 to " + MAX_PAGE_SIZE + " but was " + size);
    }
    List<SimulationStatus> wanted = List.copyOf(statuses);
    long offset = (long) (page - 1) * size;
    return new SimulationPage(
        simulations.findPage(wanted, size, offset), page, size, simulations.count(wanted));
  }

  /** What the runs of a simulation reported, in run order. */
  public List<RunSummary> summaries(UUID id) {
    return summaries.findAll(id);
  }

  /**
   * The timing of the runs of a simulation, by the number of the run. A run that was stored before
   * this was measured is not in it.
   */
  public Map<Integer, RunTiming> timings(UUID id) {
    return summaries.timings(id);
  }

  /** What one run of a simulation reported. */
  public Optional<RunSummary> summary(UUID id, int run) {
    return summaries.find(id, run);
  }

  /** The snapshot a simulation would continue from. */
  public Optional<SnapshotRecord> latestSnapshot(UUID id) {
    return snapshots.latest(id);
  }

  /**
   * Stops a simulation. One that is waiting is stopped at once. One that is running finishes its
   * current run and saves a snapshot first, so the simulation returned here is still {@link
   * SimulationStatus#RUNNING}; it becomes {@link SimulationStatus#STOPPED} shortly after.
   *
   * @return the simulation, or empty if there is none with this id
   * @throws IllegalStateException if the simulation is neither waiting nor running
   */
  public Optional<Simulation> stop(UUID id) {
    return execution.locked(() -> simulations.find(id).map(this::stop));
  }

  private Simulation stop(Simulation simulation) {
    return switch (simulation.status()) {
      case QUEUED -> {
        Simulation stopped = simulation.withStatus(SimulationStatus.STOPPED, clock.instant());
        simulations.update(stopped);
        events.changed(stopped);
        yield stopped;
      }
      case RUNNING -> {
        execution.requestStop(simulation.id());
        yield simulation;
      }
      case FINISHED, STOPPED, FAILED, INTERRUPTED ->
          throw new IllegalStateException(
              "A simulation that is " + simulation.status() + " cannot be stopped");
    };
  }

  /**
   * Puts a simulation that has ended back in the queue, to continue from its last snapshot.
   *
   * <p>A simulation that finished or was stopped has a snapshot of its last run, so it needs a
   * target above the runs it completed to have anything left to do. One that was interrupted or
   * failed was cut short: possibly after its last run was stored but before it was marked as
   * finished, and with a snapshot older than that run. It can therefore be continued with the
   * target it has: whatever runs lie after its snapshot are done again, and then it finishes.
   *
   * @param targetRuns the run to stop at from now on; empty to keep the current target
   * @return the simulation, or empty if there is none with this id
   * @throws IllegalStateException if the simulation is waiting or running, or is being removed
   * @throws IllegalArgumentException if the target leaves nothing to do, or is below the number of
   *     completed runs
   */
  public Optional<Simulation> resume(UUID id, OptionalInt targetRuns) {
    Optional<Simulation> queued =
        execution.locked(
            () -> simulations.find(id).map(simulation -> requeue(simulation, targetRuns)));
    queued.ifPresent(simulation -> submit(simulation.id()));
    return queued;
  }

  private Simulation requeue(Simulation simulation, OptionalInt targetRuns) {
    if (removals.isInProgress(simulation.id())) {
      throw new IllegalStateException("A simulation that is being removed cannot be continued");
    }
    // Checked first, so that a simulation that cannot be continued is reported as such whatever
    // target came with the request.
    Simulation queued = simulation.withStatus(SimulationStatus.QUEUED, clock.instant());
    int target = targetRuns.orElse(simulation.targetRuns());
    int completed = simulation.completedRuns();
    // A simulation that was cut short after reaching its target still has to be finished; see
    // resume.
    boolean mayEqual =
        simulation.status() == SimulationStatus.INTERRUPTED
            || simulation.status() == SimulationStatus.FAILED;
    if (target < completed || (target == completed && !mayEqual)) {
      throw new IllegalArgumentException(
          "targetRuns must be "
              + (mayEqual ? "at least" : "above")
              + " the "
              + completed
              + " runs already completed but was "
              + target);
    }
    Simulation requeued = queued.withTargetRuns(target, clock.instant());
    simulations.update(requeued);
    events.changed(requeued);
    return requeued;
  }

  /**
   * Removes a simulation with everything kept about it: its run summaries, and its snapshot in
   * storage.
   *
   * @return whether there was a simulation with this id
   * @throws IllegalStateException if the simulation is waiting or running (stop it first), or is
   *     already being removed
   */
  public boolean delete(UUID id) {
    if (!execution.locked(() -> beginRemoval(id))) {
      return false;
    }
    try {
      // Storage is called without the lock that every status change goes through: it can be
      // slow, and must not keep other simulations from starting or finishing meanwhile. This
      // simulation is protected by being marked as being removed.
      //
      // The snapshot goes first: if removing it fails, the simulation is still there to try
      // again, instead of leaving files in storage that nothing points to.
      sessions.deleteSnapshot(storage.snapshotLocation(id));
      boolean removed = simulations.delete(id);
      if (removed) {
        events.removed(id);
      }
      return removed;
    } finally {
      removals.end(id);
    }
  }

  /**
   * Checks that a simulation may be removed and marks it as being removed.
   *
   * @return whether there is such a simulation
   */
  private boolean beginRemoval(UUID id) {
    Optional<Simulation> found = simulations.find(id);
    if (found.isEmpty()) {
      return false;
    }
    SimulationStatus status = found.get().status();
    if (status.isActive()) {
      throw new IllegalStateException(
          "A simulation that is " + status + " cannot be removed; stop it first");
    }
    if (!removals.begin(id)) {
      throw new IllegalStateException("The simulation is already being removed");
    }
    return true;
  }

  /**
   * Prepares for the server stopping: running simulations pause after their current run and become
   * {@link SimulationStatus#INTERRUPTED}, and waiting ones stay in the queue for the next start.
   */
  public void shutDown() {
    execution.shutDown();
  }

  private void submit(UUID id) {
    workers.execute(() -> execution.run(id));
  }
}
