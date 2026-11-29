package io.github.aleksamcode.collider.engine;

import java.io.Serializable;

/**
 * Parameters of a collision and of the scaling equation.
 *
 * @param k1 balance between the individual and the collision penalty, in [0, 1]
 * @param k2 charge threshold of the individual penalty, in [0, 1]
 * @param k3 combined-charge threshold of the collision penalty, in [0, 2]
 * @param c1 steepness of the individual penalty, at least 1
 * @param c2 steepness of the collision penalty, at least 1
 * @param collisionEnergy energy released by every collision, greater than 0
 */
public record ScalingParameters(
    double k1, double k2, double k3, double c1, double c2, double collisionEnergy)
    implements Serializable {

  public static final double DEFAULT_K1 = 0.5;
  public static final double DEFAULT_K2 = 0.5;
  public static final double DEFAULT_K3 = 1.0;
  public static final double DEFAULT_C1 = 15.0;
  public static final double DEFAULT_C2 = 15.0;
  public static final double DEFAULT_COLLISION_ENERGY = 5.25;

  public ScalingParameters {
    Checks.inRange("k1", k1, 0.0, 1.0);
    Checks.inRange("k2", k2, 0.0, 1.0);
    Checks.inRange("k3", k3, 0.0, 2.0);
    Checks.atLeast("c1", c1, 1.0);
    Checks.atLeast("c2", c2, 1.0);
    Checks.atLeast("collisionEnergy", collisionEnergy, 0.0);
    if (collisionEnergy == 0.0) {
      throw new IllegalArgumentException("collisionEnergy must be greater than 0");
    }
  }

  public static ScalingParameters defaults() {
    return new ScalingParameters(
        DEFAULT_K1, DEFAULT_K2, DEFAULT_K3, DEFAULT_C1, DEFAULT_C2, DEFAULT_COLLISION_ENERGY);
  }

  public ScalingParameters withK1(double value) {
    return new ScalingParameters(value, k2, k3, c1, c2, collisionEnergy);
  }

  public ScalingParameters withK2(double value) {
    return new ScalingParameters(k1, value, k3, c1, c2, collisionEnergy);
  }

  public ScalingParameters withK3(double value) {
    return new ScalingParameters(k1, k2, value, c1, c2, collisionEnergy);
  }

  public ScalingParameters withC1(double value) {
    return new ScalingParameters(k1, k2, k3, value, c2, collisionEnergy);
  }

  public ScalingParameters withC2(double value) {
    return new ScalingParameters(k1, k2, k3, c1, value, collisionEnergy);
  }

  public ScalingParameters withCollisionEnergy(double value) {
    return new ScalingParameters(k1, k2, k3, c1, c2, value);
  }
}
