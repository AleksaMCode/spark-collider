package io.github.aleksamcode.collider.server.simulation;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * When a run was done, and how much of the server's time it was.
 *
 * <p>The two say different things. How long the run took is the time of the run itself, which is
 * what a runner is measured by. The moments at which runs completed also show the time between
 * them: saving what a run reported, saving the beam, and telling of it. That is what says how long
 * a simulation still needs.
 *
 * @param took how long the run itself took; never negative
 * @param completedAt when the run completed, to the microsecond, which is what the database keeps
 */
public record RunTiming(Duration took, Instant completedAt) {

  /** Checks the values, and cuts the moment to what the database keeps. */
  public RunTiming {
    Objects.requireNonNull(took, "took");
    if (took.isNegative()) {
      throw new IllegalArgumentException("took must not be negative but was " + took);
    }
    completedAt = Objects.requireNonNull(completedAt, "completedAt").truncatedTo(ChronoUnit.MICROS);
  }

  /**
   * The timing of a run that began and ended at the given moments. The clock of a machine can be
   * set back while a run is under way; such a run is said to have taken no time, not less.
   */
  public static RunTiming between(Instant begun, Instant ended) {
    Duration took = Duration.between(begun, ended);
    return new RunTiming(took.isNegative() ? Duration.ZERO : took, ended);
  }
}
