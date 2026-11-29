package io.github.aleksamcode.collider.engine;

import java.io.Serializable;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Creates the beam of the next run from the selected seed particles.
 *
 * <p>Seeds decay in pairs of new particles until the beam is full. Each decay picks its seed at
 * random from {@code seeds}, which were themselves drawn in proportion to their energy.
 */
public sealed interface Decay extends Serializable
    permits IdenticalDecay, FluctuationDecay, PairProduction, MixedDecay {

  DecayMode mode();

  /**
   * Creates a new beam from the seeds.
   *
   * @param seeds the selected seed particles; must not be empty
   * @param beamSize number of particles to create
   * @return the new beam, {@code beamSize} particles long
   */
  List<Particle> decay(List<Particle> seeds, int beamSize, RandomGenerator rng);

  /**
   * The concrete decay to use for one run. Every decay is its own answer except {@link MixedDecay},
   * which picks one of the other three.
   */
  default Decay resolve(RandomGenerator rng) {
    return this;
  }

  /** Shared argument check for implementations. */
  static void requireSeeds(List<Particle> seeds, int beamSize) {
    if (seeds.isEmpty()) {
      throw new IllegalArgumentException("At least one seed particle is required");
    }
    Checks.atLeast("beamSize", beamSize, 0);
  }
}
