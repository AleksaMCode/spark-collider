package io.github.aleksamcode.collider.engine;

import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Mixed mode: for each run, one of the three other decay modes is chosen at random.
 *
 * @param fluctuationRate used whenever {@link FluctuationDecay} is the mode chosen, in [0, 1]
 */
public record MixedDecay(double fluctuationRate) implements Decay {

  public MixedDecay {
    Checks.inRange("fluctuationRate", fluctuationRate, 0.0, 1.0);
  }

  @Override
  public DecayMode mode() {
    return DecayMode.MIXED;
  }

  @Override
  public Decay resolve(RandomGenerator rng) {
    return switch (rng.nextInt(3)) {
      case 0 -> new IdenticalDecay();
      case 1 -> new FluctuationDecay(fluctuationRate);
      default -> new PairProduction();
    };
  }

  @Override
  public List<Particle> decay(List<Particle> seeds, int beamSize, RandomGenerator rng) {
    return resolve(rng).decay(seeds, beamSize, rng);
  }
}
