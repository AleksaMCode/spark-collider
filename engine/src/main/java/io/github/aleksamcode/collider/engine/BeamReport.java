package io.github.aleksamcode.collider.engine;

import java.io.Serializable;
import java.util.List;

/**
 * What a runner measures about its beam at the end of a run's bunch crossings.
 *
 * @param statistics statistics over the whole beam
 * @param sample a uniform random sample of the beam
 * @param exampleCollisions a uniform random sample of the run's collisions
 */
public record BeamReport(
    RunStatistics statistics, List<Particle> sample, List<CollisionEvent> exampleCollisions)
    implements Serializable {

  public BeamReport {
    sample = List.copyOf(sample);
    exampleCollisions = List.copyOf(exampleCollisions);
  }

  public RunSummary toSummary(int run, DecayMode decayMode) {
    return new RunSummary(
        run,
        statistics.count(),
        statistics.meanEnergy(),
        statistics.maxEnergy(),
        statistics.totalEnergy(),
        statistics.meanCharge(),
        statistics.histogram(),
        decayMode,
        sample,
        exampleCollisions);
  }
}
