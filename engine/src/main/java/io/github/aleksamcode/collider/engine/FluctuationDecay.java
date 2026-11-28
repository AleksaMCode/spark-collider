package io.github.aleksamcode.collider.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Mode 2: a seed decays into two particles, and each of them may fluctuate. With probability {@code
 * fluctuationRate}, one quantum number of a new particle (energy or charge, chosen at random) is
 * replaced by a new random value.
 *
 * <p>A fluctuating charge is drawn from [0, 1). Energy has no upper limit of its own, so a
 * fluctuating energy is drawn from 0 up to the highest energy among the seeds.
 *
 * @param fluctuationRate probability that a new particle fluctuates, in [0, 1]
 */
public record FluctuationDecay(double fluctuationRate) implements Decay {

  public FluctuationDecay {
    Checks.inRange("fluctuationRate", fluctuationRate, 0.0, 1.0);
  }

  @Override
  public DecayMode mode() {
    return DecayMode.FLUCTUATION;
  }

  @Override
  public List<Particle> decay(List<Particle> seeds, int beamSize, RandomGenerator rng) {
    Decay.requireSeeds(seeds, beamSize);
    double maxEnergy = 0.0;
    for (Particle seed : seeds) {
      maxEnergy = Math.max(maxEnergy, seed.energy());
    }
    List<Particle> beam = new ArrayList<>(beamSize);
    while (beam.size() < beamSize) {
      Particle seed = seeds.get(rng.nextInt(seeds.size()));
      beam.add(fluctuate(seed, maxEnergy, rng));
      if (beam.size() < beamSize) {
        beam.add(fluctuate(seed, maxEnergy, rng));
      }
    }
    return beam;
  }

  private Particle fluctuate(Particle particle, double maxEnergy, RandomGenerator rng) {
    if (rng.nextDouble() >= fluctuationRate) {
      return particle;
    }
    return rng.nextBoolean()
        ? particle.withEnergy(rng.nextDouble() * maxEnergy)
        : particle.withCharge(rng.nextDouble());
  }
}
