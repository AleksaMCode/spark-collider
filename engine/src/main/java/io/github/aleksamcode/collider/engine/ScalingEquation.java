package io.github.aleksamcode.collider.engine;

/**
 * The scaling equation applied to each particle's share of the collision energy.
 *
 * <pre>
 * scale_i = 1 - [ k1 * σ(c1 * (q_i - k2)) + (1 - k1) * σ(c2 * (q_1 + q_2 - k3)) ]
 * </pre>
 *
 * <p>The bracket is a weighted average of two sigmoids, so the result is always in [0, 1].
 */
public final class ScalingEquation {

  private ScalingEquation() {}

  public static double sigmoid(double x) {
    return 1.0 / (1.0 + Math.exp(-x));
  }

  /** First term: the more highly charged this particle is (above k2), the more it loses. */
  public static double individualPenalty(double charge, ScalingParameters p) {
    return sigmoid(p.c1() * (charge - p.k2()));
  }

  /** Second term: a high combined charge (above k3) costs both particles energy. */
  public static double collisionPenalty(double combinedCharge, ScalingParameters p) {
    return sigmoid(p.c2() * (combinedCharge - p.k3()));
  }

  /** Combines the two penalties into the scaling factor. */
  public static double scale(double individualPenalty, double collisionPenalty, double k1) {
    return 1.0 - (k1 * individualPenalty + (1.0 - k1) * collisionPenalty);
  }

  /**
   * Scaling factor for a particle with charge {@code charge} colliding with a particle of charge
   * {@code otherCharge}.
   */
  public static double scale(double charge, double otherCharge, ScalingParameters p) {
    return scale(individualPenalty(charge, p), collisionPenalty(charge + otherCharge, p), p.k1());
  }
}
