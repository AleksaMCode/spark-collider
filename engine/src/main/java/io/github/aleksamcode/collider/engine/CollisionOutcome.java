package io.github.aleksamcode.collider.engine;

import java.io.Serializable;

/**
 * Everything that happened in one collision, including the intermediate values of the scaling
 * equation.
 *
 * @param first the first particle before the collision
 * @param second the second particle before the collision
 * @param firstSplit the first particle's share of the collision energy, before scaling
 * @param secondSplit the second particle's share of the collision energy, before scaling
 * @param firstIndividualPenalty σ(c1 · (q₁ − k2))
 * @param secondIndividualPenalty σ(c1 · (q₂ − k2))
 * @param collisionPenalty σ(c2 · (q₁ + q₂ − k3)), shared by both particles
 * @param firstScale scaling factor applied to the first particle's share
 * @param secondScale scaling factor applied to the second particle's share
 */
public record CollisionOutcome(
    Particle first,
    Particle second,
    double firstSplit,
    double secondSplit,
    double firstIndividualPenalty,
    double secondIndividualPenalty,
    double collisionPenalty,
    double firstScale,
    double secondScale)
    implements Serializable {

  /** Energy the first particle actually gains. */
  public double firstGain() {
    return firstSplit * firstScale;
  }

  /** Energy the second particle actually gains. */
  public double secondGain() {
    return secondSplit * secondScale;
  }

  public Particle firstAfter() {
    return first.gain(firstGain());
  }

  public Particle secondAfter() {
    return second.gain(secondGain());
  }
}
