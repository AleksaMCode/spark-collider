package io.github.aleksamcode.collider.spark;

import io.github.aleksamcode.collider.engine.Particle;
import java.io.Serializable;
import java.util.Objects;
import org.apache.spark.api.java.JavaRDD;

/**
 * A beam loaded from storage, with what is needed to continue its simulation exactly.
 *
 * @param beam the particles, in the layout they were saved in
 * @param completedRuns number of runs the simulation had completed when the beam was saved
 */
public record BeamSnapshot(JavaRDD<Particle> beam, int completedRuns) implements Serializable {

  /** Validates the snapshot. */
  public BeamSnapshot {
    Objects.requireNonNull(beam, "beam");
    if (completedRuns < 0) {
      throw new IllegalArgumentException("completedRuns must be >= 0 but was " + completedRuns);
    }
  }
}
