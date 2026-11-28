package io.github.aleksamcode.collider.engine;

import java.util.List;
import java.util.random.RandomGenerator;

/** Chooses the seed particles for the next run. */
@FunctionalInterface
public interface Selector {

  /**
   * Selects seeds from the beam.
   *
   * @param beam the particles to choose from; must not be empty
   * @param count number of seeds to select
   * @return {@code count} selected particles; a particle may appear more than once
   */
  List<Particle> select(List<Particle> beam, int count, RandomGenerator rng);
}
