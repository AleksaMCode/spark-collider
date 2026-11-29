package io.github.aleksamcode.collider.engine;

import java.io.Serializable;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Chooses the seed particles for the next run. A selector is part of a simulation's configuration,
 * so it must be serialisable.
 */
@FunctionalInterface
public interface Selector extends Serializable {

  /**
   * Selects seeds from the beam.
   *
   * @param beam the particles to choose from; must not be empty
   * @param count number of seeds to select
   * @return {@code count} selected particles; a particle may appear more than once
   */
  List<Particle> select(List<Particle> beam, int count, RandomGenerator rng);
}
