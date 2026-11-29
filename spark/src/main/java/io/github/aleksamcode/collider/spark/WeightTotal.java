package io.github.aleksamcode.collider.spark;

import java.io.Serializable;
import java.util.List;

/**
 * The total selection weight of a partition, held in a form that cannot overflow.
 *
 * <p>Adding up large weights directly can exceed the largest double even though every weight is
 * valid. So the total is kept as two numbers: the largest weight, and the sum of all weights as
 * fractions of it. Each fraction is at most 1, so that sum is at most the number of particles. The
 * true total is {@code largest * scaledSum}, which is never computed.
 *
 * @param largest the largest weight in the partition; zero if no particle has any weight
 * @param scaledSum the sum of the weights divided by {@code largest}; zero if {@code largest} is
 */
record WeightTotal(double largest, double scaledSum) implements Serializable {

  /**
   * Adds up the weights of a partition.
   *
   * @throws IllegalArgumentException if a weight is negative or not finite
   */
  static WeightTotal of(double... weights) {
    double largest = 0.0;
    for (double weight : weights) {
      if (!Double.isFinite(weight) || weight < 0.0) {
        throw new IllegalArgumentException(
            "A selection weight must be a finite value >= 0 but was " + weight);
      }
      largest = Math.max(largest, weight);
    }
    if (largest == 0.0) {
      return new WeightTotal(0.0, 0.0);
    }
    double scaledSum = 0.0;
    for (double weight : weights) {
      scaledSum += weight / largest;
    }
    return new WeightTotal(largest, scaledSum);
  }

  /**
   * Puts the totals of several partitions on one scale, so they can be compared. Each result is the
   * partition's total as a fraction of the largest single weight anywhere, which keeps the
   * proportions between partitions and cannot overflow.
   */
  static double[] onCommonScale(List<WeightTotal> totals) {
    double largest = 0.0;
    for (WeightTotal total : totals) {
      largest = Math.max(largest, total.largest());
    }
    double[] scaled = new double[totals.size()];
    if (largest == 0.0) {
      return scaled;
    }
    for (int i = 0; i < scaled.length; i++) {
      WeightTotal total = totals.get(i);
      scaled[i] = total.scaledSum() * (total.largest() / largest);
    }
    return scaled;
  }
}
