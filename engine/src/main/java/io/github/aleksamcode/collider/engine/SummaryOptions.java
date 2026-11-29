package io.github.aleksamcode.collider.engine;

import java.io.Serializable;

/**
 * How much detail a run summary carries.
 *
 * @param sampleSize maximum number of particles in the plotted sample
 * @param exampleCollisions maximum number of example collisions kept per run
 * @param histogramBins number of bins in the charge histogram
 */
public record SummaryOptions(int sampleSize, int exampleCollisions, int histogramBins)
    implements Serializable {

  public SummaryOptions {
    Checks.atLeast("sampleSize", sampleSize, 0);
    Checks.atLeast("exampleCollisions", exampleCollisions, 0);
    Checks.atLeast("histogramBins", histogramBins, 1);
  }

  public static SummaryOptions defaults() {
    return new SummaryOptions(2_000, 8, ChargeHistogram.DEFAULT_BINS);
  }
}
