package io.github.aleksamcode.collider.server.simulation;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A simulation as the server keeps track of it: what was asked for, and how far it has got.
 *
 * @param id identifies the simulation
 * @param spec its settings
 * @param status where it is in its life
 * @param completedRuns number of runs completed so far
 * @param targetRuns the run it stops at; continuing a simulation raises this
 * @param error why it failed, if it did, in words that are safe to show to callers of the API. The
 *     failure itself, with its details, is in the server log.
 * @param createdAt when it was created
 * @param updatedAt when it last changed
 */
public record Simulation(
    UUID id,
    SimulationSpec spec,
    SimulationStatus status,
    int completedRuns,
    int targetRuns,
    Optional<String> error,
    Instant createdAt,
    Instant updatedAt) {

  /**
   * Validates the simulation. The times are cut to the microsecond, as the database keeps them, so
   * that a simulation read back from the database equals the one that was stored.
   */
  public Simulation {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(spec, "spec");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(error, "error");
    createdAt = Objects.requireNonNull(createdAt, "createdAt").truncatedTo(ChronoUnit.MICROS);
    updatedAt = Objects.requireNonNull(updatedAt, "updatedAt").truncatedTo(ChronoUnit.MICROS);
    if (completedRuns < 0) {
      throw new IllegalArgumentException("completedRuns must be >= 0 but was " + completedRuns);
    }
    if (targetRuns < 1) {
      throw new IllegalArgumentException("targetRuns must be >= 1 but was " + targetRuns);
    }
  }

  /** A new simulation, waiting for its turn to run the runs its settings ask for. */
  public static Simulation queued(UUID id, SimulationSpec spec, Instant now) {
    return new Simulation(
        id, spec, SimulationStatus.QUEUED, 0, spec.runs(), Optional.empty(), now, now);
  }

  /**
   * This simulation in another status.
   *
   * @throws IllegalStateException if a simulation in the current status cannot move to that one
   */
  public Simulation withStatus(SimulationStatus next, Instant now) {
    if (!status.canBecome(next)) {
      throw new IllegalStateException("A simulation that is " + status + " cannot become " + next);
    }
    return new Simulation(
        id, spec, next, completedRuns, targetRuns, Optional.empty(), createdAt, now);
  }

  /** This simulation after it failed with the given error. */
  public Simulation failed(String message, Instant now) {
    Simulation failed = withStatus(SimulationStatus.FAILED, now);
    return new Simulation(
        id,
        spec,
        failed.status,
        completedRuns,
        targetRuns,
        Optional.of(message),
        createdAt,
        failed.updatedAt);
  }

  /** This simulation after completing another run. */
  public Simulation withCompletedRuns(int runs, Instant now) {
    return new Simulation(id, spec, status, runs, targetRuns, error, createdAt, now);
  }

  /** This simulation asked to run until the given run. */
  public Simulation withTargetRuns(int runs, Instant now) {
    return new Simulation(id, spec, status, completedRuns, runs, error, createdAt, now);
  }
}
