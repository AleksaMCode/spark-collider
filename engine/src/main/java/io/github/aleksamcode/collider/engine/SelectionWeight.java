package io.github.aleksamcode.collider.engine;

import java.io.Serializable;

/**
 * Decides how strongly a particle is favoured when the seeds of the next run are selected. A
 * particle is selected with probability proportional to its weight.
 *
 * <p>A weight depends on that one particle only, never on the rest of the beam. That is what lets
 * the same strategy run unchanged whether the beam is in one list or spread across machines: the
 * drawing itself is done by the runner. A selection weight is part of a simulation's configuration,
 * so it must be serialisable.
 */
@FunctionalInterface
public interface SelectionWeight extends Serializable {

  /**
   * The weight of one particle.
   *
   * @return a finite value of at least zero; a particle with zero weight is never selected unless
   *     every weight is zero
   */
  double weight(Particle particle);
}
