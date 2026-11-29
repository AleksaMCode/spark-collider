package io.github.aleksamcode.collider.engine;

import java.io.Serializable;
import java.util.List;

/**
 * What a run reports once it has finished. It describes the beam after the run's bunch crossings
 * and before selection and decay replace it.
 *
 * @param run the run number, starting at 1
 * @param particleCount number of particles in the beam
 * @param meanEnergy mean particle energy
 * @param maxEnergy highest particle energy
 * @param totalEnergy sum of all particle energies
 * @param meanCharge mean particle charge
 * @param chargeHistogram distribution of charge across the beam
 * @param decayMode the decay mode that created the next beam; never {@link DecayMode#MIXED}
 * @param sample a uniform random sample of the beam, for plotting
 * @param exampleCollisions a uniform random sample of the run's collisions
 */
public record RunSummary(
    int run,
    long particleCount,
    double meanEnergy,
    double maxEnergy,
    double totalEnergy,
    double meanCharge,
    ChargeHistogram chargeHistogram,
    DecayMode decayMode,
    List<Particle> sample,
    List<CollisionEvent> exampleCollisions)
    implements Serializable {

  public RunSummary {
    sample = List.copyOf(sample);
    exampleCollisions = List.copyOf(exampleCollisions);
  }
}
