package io.github.aleksamcode.collider.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/** Mode 1: a seed decays into two particles identical to itself. */
public record IdenticalDecay() implements Decay {

  @Override
  public DecayMode mode() {
    return DecayMode.IDENTICAL;
  }

  @Override
  public List<Particle> decay(List<Particle> seeds, int beamSize, RandomGenerator rng) {
    Decay.requireSeeds(seeds, beamSize);
    List<Particle> beam = new ArrayList<>(beamSize);
    while (beam.size() < beamSize) {
      Particle seed = seeds.get(rng.nextInt(seeds.size()));
      beam.add(seed);
      if (beam.size() < beamSize) {
        beam.add(seed);
      }
    }
    return beam;
  }
}
