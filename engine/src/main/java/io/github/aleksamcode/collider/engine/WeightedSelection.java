package io.github.aleksamcode.collider.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Draws particles at random with probability proportional to their weight, for a beam held in one
 * list. Drawing is with replacement, so a heavily weighted particle can be drawn more than once.
 */
public final class WeightedSelection {

  private WeightedSelection() {}

  /**
   * Draws {@code count} particles from the beam.
   *
   * @param beam the particles to choose from; must not be empty
   * @param weight gives each particle its weight
   * @param count number of particles to draw
   * @return the drawn particles; a particle may appear more than once
   * @throws IllegalArgumentException if a weight is negative or not finite
   */
  public static List<Particle> draw(
      List<Particle> beam, SelectionWeight weight, int count, RandomGenerator rng) {
    Checks.atLeast("count", count, 0);
    double[] weights = new double[beam.size()];
    for (int i = 0; i < weights.length; i++) {
      weights[i] = weight.weight(beam.get(i));
    }
    CumulativeDistribution distribution = CumulativeDistribution.of(weights);
    List<Particle> drawn = new ArrayList<>(count);
    for (int i = 0; i < count; i++) {
      drawn.add(beam.get(distribution.pick(rng)));
    }
    return drawn;
  }
}
