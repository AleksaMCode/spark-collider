package io.github.aleksamcode.collider.engine;

import java.io.Serializable;

/**
 * A single individual in the simulation.
 *
 * @param energy accumulated energy, in [0, {@link Double#MAX_VALUE}]
 * @param charge how strongly the particle claims energy in a collision, in [0, 1]
 */
public record Particle(double energy, double charge) implements Serializable {

  public Particle {
    Checks.atLeast("energy", energy, 0.0);
    Checks.inRange("charge", charge, 0.0, 1.0);
  }

  public static Particle of(double energy, double charge) {
    return new Particle(energy, charge);
  }

  public Particle withEnergy(double newEnergy) {
    return new Particle(newEnergy, charge);
  }

  public Particle withCharge(double newCharge) {
    return new Particle(energy, newCharge);
  }

  /** Returns a copy with {@code amount} added to the energy, capped at the largest double. */
  public Particle gain(double amount) {
    Checks.atLeast("amount", amount, 0.0);
    return new Particle(Math.min(energy + amount, Double.MAX_VALUE), charge);
  }
}
