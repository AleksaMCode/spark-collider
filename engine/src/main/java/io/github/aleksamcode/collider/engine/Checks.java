package io.github.aleksamcode.collider.engine;

/** Argument checks shared by the engine's records. */
final class Checks {

  private Checks() {}

  static double inRange(String name, double value, double min, double max) {
    // Written so that NaN fails the check.
    if (!(value >= min && value <= max)) {
      throw new IllegalArgumentException(
          name + " must be in [" + min + ", " + max + "] but was " + value);
    }
    return value;
  }

  static double atLeast(String name, double value, double min) {
    if (!(value >= min) || Double.isInfinite(value)) {
      throw new IllegalArgumentException(
          name + " must be a finite value >= " + min + " but was " + value);
    }
    return value;
  }

  static int atLeast(String name, int value, int min) {
    if (value < min) {
      throw new IllegalArgumentException(name + " must be >= " + min + " but was " + value);
    }
    return value;
  }
}
