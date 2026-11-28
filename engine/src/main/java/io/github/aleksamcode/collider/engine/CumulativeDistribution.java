package io.github.aleksamcode.collider.engine;

import java.util.random.RandomGenerator;

/**
 * Picks an index with probability proportional to its weight.
 *
 * <p>The weights are summed into a running total once. A uniform random number then selects the
 * index whose cumulative range contains it, found by binary search. The weights themselves are
 * never changed.
 */
public final class CumulativeDistribution {

  private final double[] cumulative;
  private final double total;

  private CumulativeDistribution(double... cumulative) {
    this.cumulative = cumulative;
    this.total = cumulative[cumulative.length - 1];
  }

  /**
   * Builds the distribution of the given weights.
   *
   * @param weights non-negative weights; at least one is required
   */
  public static CumulativeDistribution of(double... weights) {
    if (weights.length == 0) {
      throw new IllegalArgumentException("At least one weight is required");
    }
    double[] cumulative = new double[weights.length];
    double sum = 0.0;
    for (int i = 0; i < weights.length; i++) {
      Checks.atLeast("weight", weights[i], 0.0);
      sum += weights[i];
      cumulative[i] = sum;
    }
    return new CumulativeDistribution(cumulative);
  }

  public int size() {
    return cumulative.length;
  }

  /** The sum of all weights. */
  public double total() {
    return total;
  }

  /** Cumulative probability up to and including {@code index}; the last one is 1. */
  public double cumulativeProbability(int index) {
    return usable() ? cumulative[index] / total : (index + 1.0) / cumulative.length;
  }

  public int pick(RandomGenerator rng) {
    return pick(rng.nextDouble());
  }

  /**
   * Returns the index whose cumulative range contains {@code u}.
   *
   * @param u a uniform random number in [0, 1)
   */
  public int pick(double u) {
    Checks.inRange("u", u, 0.0, 1.0);
    int n = cumulative.length;
    if (!usable()) {
      // No weight to go by (all zero, or the sum overflowed): every index is equally likely.
      return Math.min((int) (u * n), n - 1);
    }
    double target = u * total;
    int low = 0;
    int high = n - 1;
    // Find the first index whose cumulative weight is greater than the target.
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (cumulative[middle] > target) {
        high = middle;
      } else {
        low = middle + 1;
      }
    }
    return low;
  }

  private boolean usable() {
    return total > 0.0 && Double.isFinite(total);
  }
}
