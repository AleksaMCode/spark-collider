package io.github.aleksamcode.collider.engine;

import java.util.random.RandomGenerator;

/**
 * Picks an index with probability proportional to its weight.
 *
 * <p>The weights are summed into a running total once. A uniform random number then selects the
 * index whose cumulative range contains it, found by binary search. The weights themselves are
 * never changed.
 *
 * <p>Weights whose sum is too large for a double keep their proportions. If every weight is zero,
 * all indexes are equally likely.
 */
public final class CumulativeDistribution {

  /** Running sums of the weights, divided by a common factor if their plain sum overflows. */
  private final double[] cumulative;

  /** The last running sum, which the others are measured against. Always finite. */
  private final double normaliser;

  /** The true sum of the weights, which is infinite if it overflows. */
  private final double total;

  private CumulativeDistribution(double[] cumulative, double total) {
    this.cumulative = cumulative;
    this.normaliser = cumulative[cumulative.length - 1];
    this.total = total;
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
    double total = 0.0;
    double largest = 0.0;
    for (double weight : weights) {
      Checks.atLeast("weight", weight, 0.0);
      total += weight;
      largest = Math.max(largest, weight);
    }
    // If the plain sum overflows, add up the weights as fractions of the largest one instead.
    // Each fraction is at most 1, so that sum cannot overflow, and the ratios are unchanged.
    double scale = Double.isInfinite(total) ? largest : 1.0;
    double[] cumulative = new double[weights.length];
    double sum = 0.0;
    for (int i = 0; i < weights.length; i++) {
      sum += weights[i] / scale;
      cumulative[i] = sum;
    }
    return new CumulativeDistribution(cumulative, total);
  }

  public int size() {
    return cumulative.length;
  }

  /** The sum of all weights, which is infinite if it is too large for a double. */
  public double total() {
    return total;
  }

  /** Cumulative probability up to and including {@code index}; the last one is 1. */
  public double cumulativeProbability(int index) {
    return usable() ? cumulative[index] / normaliser : (index + 1.0) / cumulative.length;
  }

  public int pick(RandomGenerator rng) {
    return pick(rng.nextDouble());
  }

  /**
   * Returns the index whose cumulative range contains {@code u}. An index with zero weight is never
   * returned unless every weight is zero.
   *
   * @param u a uniform random number in [0, 1)
   * @throws IllegalArgumentException if {@code u} is outside [0, 1)
   */
  public int pick(double u) {
    // Written so that NaN fails the check.
    if (!(u >= 0.0 && u < 1.0)) {
      throw new IllegalArgumentException("u must be in [0, 1) but was " + u);
    }
    int n = cumulative.length;
    if (!usable()) {
      // No weight to go by, because all are zero: every index is equally likely.
      return Math.min((int) (u * n), n - 1);
    }
    int low = 0;
    int high = n - 1;
    // Find the first index whose cumulative probability is greater than u. The comparison is
    // made on probabilities, not on u scaled up to the weights: with very small weights, scaling
    // u can round it up to a running sum and skip past the index that owns the range. The last
    // index with any weight has probability exactly 1, which is always greater than u.
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (cumulative[middle] / normaliser > u) {
        high = middle;
      } else {
        low = middle + 1;
      }
    }
    return low;
  }

  /** Whether any weight is greater than zero. */
  private boolean usable() {
    return normaliser > 0.0;
  }
}
