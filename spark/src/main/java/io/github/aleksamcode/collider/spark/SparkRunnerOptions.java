package io.github.aleksamcode.collider.spark;

import java.io.Serializable;

/**
 * How a {@link SparkBeamRunner} uses Spark.
 *
 * @param partitions number of partitions the beam is split into, at least 1. Particles only collide
 *     with particles in the same partition during a run, and are redistributed at random before
 *     every run.
 */
public record SparkRunnerOptions(int partitions) implements Serializable {

  /**
   * The fewest particles a partition should hold on average. Particles are assigned to partitions
   * at random, so sizes vary; keeping the average well above this makes a partition with fewer than
   * two particles, which could not collide, practically impossible.
   */
  public static final int MIN_PARTICLES_PER_PARTITION = 100;

  /** Validates the options. */
  public SparkRunnerOptions {
    if (partitions < 1) {
      throw new IllegalArgumentException("partitions must be >= 1 but was " + partitions);
    }
  }

  /**
   * The number of partitions actually used for a beam of the given size: the requested number,
   * reduced if the beam is too small to fill that many partitions.
   */
  public int partitionsFor(long beamSize) {
    long supported = Math.max(1, beamSize / MIN_PARTICLES_PER_PARTITION);
    return (int) Math.min(partitions, supported);
  }
}
