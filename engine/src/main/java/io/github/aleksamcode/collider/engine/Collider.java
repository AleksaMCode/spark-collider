package io.github.aleksamcode.collider.engine;

/** Collides two particles. Pure: the same inputs always give the same outcome. */
public final class Collider {

  private Collider() {}

  public static CollisionOutcome collide(Particle first, Particle second, ScalingParameters p) {
    double q1 = first.charge();
    double q2 = second.charge();
    double combined = q1 + q2;

    // Two uncharged particles split the energy evenly, which also avoids dividing by zero.
    double firstShare = combined == 0.0 ? 0.5 : q1 / combined;
    double firstSplit = p.collisionEnergy() * firstShare;
    double secondSplit = p.collisionEnergy() - firstSplit;

    double firstIndividual = ScalingEquation.individualPenalty(q1, p);
    double secondIndividual = ScalingEquation.individualPenalty(q2, p);
    double collisionPenalty = ScalingEquation.collisionPenalty(combined, p);

    return new CollisionOutcome(
        first,
        second,
        firstSplit,
        secondSplit,
        firstIndividual,
        secondIndividual,
        collisionPenalty,
        ScalingEquation.scale(firstIndividual, collisionPenalty, p.k1()),
        ScalingEquation.scale(secondIndividual, collisionPenalty, p.k1()));
  }
}
