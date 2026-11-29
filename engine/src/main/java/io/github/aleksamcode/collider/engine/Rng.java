package io.github.aleksamcode.collider.engine;

import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;

/**
 * Creates the random generators used by a simulation.
 *
 * <p>Nothing in the engine creates its own generator: one is always passed in, derived from the
 * simulation seed. That makes a simulation reproducible and gives every run, step and partition its
 * own independent stream.
 */
public final class Rng {

  private static final String ALGORITHM = "L64X128MixRandom";
  private static final long GOLDEN_GAMMA = 0x9E3779B97F4A7C15L;

  private Rng() {}

  /** A fresh seed for a simulation that was not given one. */
  public static long randomSeed() {
    return RandomGenerator.getDefault().nextLong();
  }

  public static RandomGenerator create(long seed) {
    return RandomGeneratorFactory.of(ALGORITHM).create(seed);
  }

  /**
   * Creates the generator for one stream of a simulation, for example {@code forStream(seed, run,
   * partition)}. Different keys give unrelated streams.
   */
  public static RandomGenerator forStream(long seed, long... keys) {
    long state = seed;
    for (long key : keys) {
      state = mix(mix(state + GOLDEN_GAMMA) ^ mix(key + GOLDEN_GAMMA));
    }
    return create(state);
  }

  /** The SplitMix64 finaliser. */
  private static long mix(long value) {
    long z = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
    z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
    return z ^ (z >>> 31);
  }
}
