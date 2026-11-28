package io.github.aleksamcode.collider.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Selects particles at random with probability proportional to their energy, with replacement, so a
 * highly energetic particle can be selected more than once.
 */
public final class EnergySelector implements Selector {

  @Override
  public List<Particle> select(List<Particle> beam, int count, RandomGenerator rng) {
    Checks.atLeast("count", count, 0);
    double[] energies = new double[beam.size()];
    for (int i = 0; i < energies.length; i++) {
      energies[i] = beam.get(i).energy();
    }
    CumulativeDistribution distribution = CumulativeDistribution.of(energies);
    List<Particle> seeds = new ArrayList<>(count);
    for (int i = 0; i < count; i++) {
      seeds.add(beam.get(distribution.pick(rng)));
    }
    return seeds;
  }
}
