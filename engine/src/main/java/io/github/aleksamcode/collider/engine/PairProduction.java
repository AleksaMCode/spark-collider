package io.github.aleksamcode.collider.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Mode 3: two seeds are combined, and each new particle takes its energy from one of them and its
 * charge from one of them, chosen at random.
 */
public record PairProduction() implements Decay {

  @Override
  public DecayMode mode() {
    return DecayMode.PAIR_PRODUCTION;
  }

  @Override
  public List<Particle> decay(List<Particle> seeds, int beamSize, RandomGenerator rng) {
    Decay.requireSeeds(seeds, beamSize);
    List<Particle> beam = new ArrayList<>(beamSize);
    while (beam.size() < beamSize) {
      int firstIndex = rng.nextInt(seeds.size());
      int secondIndex = firstIndex;
      if (seeds.size() > 1) {
        // Pick a different seed: any index except the first one.
        secondIndex = (firstIndex + 1 + rng.nextInt(seeds.size() - 1)) % seeds.size();
      }
      Particle first = seeds.get(firstIndex);
      Particle second = seeds.get(secondIndex);
      beam.add(mix(first, second, rng));
      if (beam.size() < beamSize) {
        beam.add(mix(first, second, rng));
      }
    }
    return beam;
  }

  private static Particle mix(Particle first, Particle second, RandomGenerator rng) {
    double energy = rng.nextBoolean() ? first.energy() : second.energy();
    double charge = rng.nextBoolean() ? first.charge() : second.charge();
    return new Particle(energy, charge);
  }
}
