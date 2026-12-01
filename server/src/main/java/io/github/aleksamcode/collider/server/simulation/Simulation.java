package io.github.aleksamcode.collider.server.simulation;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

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
 * @param name what it is called, if it was given a name
 */
public record Simulation(
    UUID id,
    SimulationSpec spec,
    SimulationStatus status,
    int completedRuns,
    int targetRuns,
    Optional<String> error,
    Instant createdAt,
    Instant updatedAt,
    Optional<String> name) {

  /** The most characters a name may have. */
  public static final int MAX_NAME_LENGTH = 100;

  /**
   * A simulation without a name.
   *
   * @see #Simulation(UUID, SimulationSpec, SimulationStatus, int, int, Optional, Instant, Instant,
   *     Optional)
   */
  public Simulation(
      UUID id,
      SimulationSpec spec,
      SimulationStatus status,
      int completedRuns,
      int targetRuns,
      Optional<String> error,
      Instant createdAt,
      Instant updatedAt) {
    this(
        id, spec, status, completedRuns, targetRuns, error, createdAt, updatedAt, Optional.empty());
  }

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
    // A name is kept without the spaces around it, and a name of nothing is no name.
    name = Objects.requireNonNull(name, "name").map(String::strip).filter(kept -> !kept.isEmpty());
    if (name.isPresent() && name.get().length() > MAX_NAME_LENGTH) {
      throw new IllegalArgumentException(
          "name must have at most "
              + MAX_NAME_LENGTH
              + " characters but has "
              + name.get().length());
    }
  }

  /** The name that was asked for, as a simulation keeps it; none for null. */
  public static Optional<String> nameFrom(@Nullable String asked) {
    return Optional.ofNullable(asked).map(String::strip).filter(kept -> !kept.isEmpty());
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
        id, spec, next, completedRuns, targetRuns, Optional.empty(), createdAt, now, name);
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
        failed.updatedAt,
        name);
  }

  /** This simulation after completing another run. */
  public Simulation withCompletedRuns(int runs, Instant now) {
    return new Simulation(id, spec, status, runs, targetRuns, error, createdAt, now, name);
  }

  /** This simulation asked to run until the given run. */
  public Simulation withTargetRuns(int runs, Instant now) {
    return new Simulation(id, spec, status, completedRuns, runs, error, createdAt, now, name);
  }

  /**
   * This simulation called something else, or nothing, from the given moment on.
   *
   * @throws IllegalArgumentException if the name is longer than a name may be
   */
  public Simulation renamed(Optional<String> to, Instant now) {
    return new Simulation(id, spec, status, completedRuns, targetRuns, error, createdAt, now, to);
  }

  /**
   * This simulation as it is, under the given name. For a name that was read, not one that is given
   * now: when the simulation last changed stays what it was.
   */
  public Simulation withName(Optional<String> current) {
    return new Simulation(
        id, spec, status, completedRuns, targetRuns, error, createdAt, updatedAt, current);
  }
}
