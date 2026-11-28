package io.github.aleksamcode.collider.engine;

import java.util.Objects;
import java.util.random.RandomGenerator;

/**
 * Runs bunch crossings over a group of particles.
 *
 * <p>In each crossing the particles are paired at random and every particle collides. With an odd
 * number of particles, the one left over collides with a randomly chosen partner, which therefore
 * collides twice.
 */
public final class BunchCrossing {

  private BunchCrossing() {}

  /**
   * Runs {@code crossings} bunch crossings, updating {@code particles} in place. Fewer than two
   * particles cannot collide, so the array is then left unchanged.
   */
  public static void run(
      Particle[] particles,
      int crossings,
      ScalingParameters params,
      RandomGenerator rng,
      CollisionListener listener) {
    Objects.requireNonNull(params, "params");
    Objects.requireNonNull(rng, "rng");
    Objects.requireNonNull(listener, "listener");
    Checks.atLeast("crossings", crossings, 0);

    int n = particles.length;
    if (n < 2) {
      return;
    }
    // Counting from zero keeps the counter from overflowing when crossings is Integer.MAX_VALUE;
    // listeners still see crossing numbers that start at 1.
    for (int crossing = 0; crossing < crossings; crossing++) {
      shuffle(particles, rng);
      for (int i = 0; i + 1 < n; i += 2) {
        collide(particles, i, i + 1, crossing + 1, params, listener);
      }
      if (n % 2 == 1) {
        collide(particles, n - 1, rng.nextInt(n - 1), crossing + 1, params, listener);
      }
    }
  }

  private static void collide(
      Particle[] particles,
      int i,
      int j,
      int crossing,
      ScalingParameters params,
      CollisionListener listener) {
    CollisionOutcome outcome = Collider.collide(particles[i], particles[j], params);
    particles[i] = outcome.firstAfter();
    particles[j] = outcome.secondAfter();
    listener.onCollision(crossing, outcome);
  }

  /** Fisher–Yates shuffle. */
  static void shuffle(Particle[] particles, RandomGenerator rng) {
    for (int i = particles.length - 1; i > 0; i--) {
      int j = rng.nextInt(i + 1);
      Particle swap = particles[i];
      particles[i] = particles[j];
      particles[j] = swap;
    }
  }
}
