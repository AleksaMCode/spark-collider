package io.github.aleksamcode.collider.server.config;

import io.github.aleksamcode.collider.engine.SummaryOptions;

/**
 * How the server runs simulations.
 *
 * @param maxConcurrent how many simulations run at the same time; the others wait their turn
 * @param snapshotEveryRuns a snapshot of the beam is saved after every this many runs, as well as
 *     when a simulation stops or finishes
 * @param sampleSize how many particles of the beam are kept in each run summary, for plotting
 * @param partitions number of partitions a beam is split into on Spark. It affects which particles
 *     meet, so changing it changes the results of simulations that are continued afterwards.
 */
public record SimulationSettings(
    int maxConcurrent, int snapshotEveryRuns, int sampleSize, int partitions) {

  /** Validates the settings. */
  public SimulationSettings {
    atLeast("maxConcurrent", maxConcurrent, 1);
    atLeast("snapshotEveryRuns", snapshotEveryRuns, 1);
    atLeast("sampleSize", sampleSize, 0);
    atLeast("partitions", partitions, 1);
  }

  /** The settings used when nothing else is asked for. */
  public static SimulationSettings defaults() {
    return new SimulationSettings(1, 10, 500, 8);
  }

  /** How much detail the run summaries carry. */
  public SummaryOptions summaryOptions() {
    SummaryOptions defaults = SummaryOptions.defaults();
    return new SummaryOptions(sampleSize, defaults.exampleCollisions(), defaults.histogramBins());
  }

  private static void atLeast(String name, int value, int minimum) {
    if (value < minimum) {
      throw new IllegalArgumentException(name + " must be >= " + minimum + " but was " + value);
    }
  }
}
