package io.github.aleksamcode.collider.engine;

/**
 * Selection proportional to energy: a particle with twice the energy is twice as likely to be
 * selected.
 */
public record EnergyWeight() implements SelectionWeight {

  @Override
  public double weight(Particle particle) {
    return particle.energy();
  }
}
