package io.github.aleksamcode.collider.server.api;

import io.github.aleksamcode.collider.engine.DecayMode;
import io.github.aleksamcode.collider.engine.RunSummary;
import java.util.List;

/**
 * The figures of one run, without its particle sample and example collisions. A simulation is
 * listed with one of these per run, which stays small however many runs there are; the full summary
 * of a run is asked for by its number.
 *
 * @param run the run number, starting at 1
 * @param particleCount number of particles in the beam
 * @param meanEnergy mean particle energy
 * @param maxEnergy highest particle energy
 * @param totalEnergy sum of all particle energies
 * @param meanCharge mean particle charge
 * @param chargeHistogram number of particles in each equally wide charge bin between 0 and 1
 * @param decayMode the decay mode that created the next beam
 */
public record RunOverview(
    int run,
    long particleCount,
    double meanEnergy,
    double maxEnergy,
    double totalEnergy,
    double meanCharge,
    List<Long> chargeHistogram,
    DecayMode decayMode) {

  /** Copies the histogram, so the record cannot be changed through it. */
  public RunOverview {
    chargeHistogram = List.copyOf(chargeHistogram);
  }

  /** The figures of a run summary. */
  public static RunOverview of(RunSummary summary) {
    return new RunOverview(
        summary.run(),
        summary.particleCount(),
        summary.meanEnergy(),
        summary.maxEnergy(),
        summary.totalEnergy(),
        summary.meanCharge(),
        summary.chargeHistogram().counts(),
        summary.decayMode());
  }
}
