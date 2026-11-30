package io.github.aleksamcode.collider.server.simulation;

import java.util.Set;

/** Where a simulation is in its life. */
public enum SimulationStatus {
  /** Waiting for its turn to run. */
  QUEUED,
  /** Running now. */
  RUNNING,
  /** Ran all the runs it was asked for. */
  FINISHED,
  /** Stopped by the user before it finished. */
  STOPPED,
  /** Ended by an error. It can be tried again from its last snapshot. */
  FAILED,
  /** Was running when the server stopped. */
  INTERRUPTED;

  /**
   * Whether a simulation in this status may move to the given one. A simulation is queued again
   * when it is continued, which is possible once it is no longer waiting or running. That includes
   * one that failed: what made it fail, such as storage that could not be reached, may have passed,
   * and everything up to its last snapshot is still good.
   */
  public boolean canBecome(SimulationStatus next) {
    return next != this && successors().contains(next);
  }

  private Set<SimulationStatus> successors() {
    return switch (this) {
      // FAILED: when it cannot even be started, for example because the database is down.
      case QUEUED -> Set.of(RUNNING, STOPPED, FAILED);
      case RUNNING -> Set.of(FINISHED, STOPPED, FAILED, INTERRUPTED);
      case FINISHED, STOPPED, FAILED, INTERRUPTED -> Set.of(QUEUED);
    };
  }

  /** Whether the simulation is waiting or running, so that it cannot be continued or changed. */
  public boolean isActive() {
    return this == QUEUED || this == RUNNING;
  }
}
