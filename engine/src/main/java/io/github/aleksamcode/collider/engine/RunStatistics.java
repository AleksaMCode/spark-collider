package io.github.aleksamcode.collider.engine;

import java.io.Serializable;
import java.util.Arrays;

/**
 * Accumulates beam statistics one particle at a time. Two accumulators can be merged, so the
 * statistics can be built per partition and then combined.
 */
public final class RunStatistics implements Serializable {

  private static final long serialVersionUID = 1L;

  private final long[] chargeBins;
  private long count;
  private double totalEnergy;
  private double maxEnergy;
  private double totalCharge;

  public RunStatistics(int histogramBins) {
    this.chargeBins = new long[Checks.atLeast("histogramBins", histogramBins, 1)];
  }

  public RunStatistics add(Particle particle) {
    count++;
    totalEnergy += particle.energy();
    maxEnergy = Math.max(maxEnergy, particle.energy());
    totalCharge += particle.charge();
    chargeBins[ChargeHistogram.binOf(particle.charge(), chargeBins.length)]++;
    return this;
  }

  /** Adds everything {@code other} has counted to this accumulator and returns this. */
  public RunStatistics merge(RunStatistics other) {
    if (other.chargeBins.length != chargeBins.length) {
      throw new IllegalArgumentException("Cannot merge statistics with different bin counts");
    }
    count += other.count;
    totalEnergy += other.totalEnergy;
    maxEnergy = Math.max(maxEnergy, other.maxEnergy);
    totalCharge += other.totalCharge;
    for (int i = 0; i < chargeBins.length; i++) {
      chargeBins[i] += other.chargeBins[i];
    }
    return this;
  }

  public long count() {
    return count;
  }

  public double totalEnergy() {
    return totalEnergy;
  }

  public double maxEnergy() {
    return maxEnergy;
  }

  public double meanEnergy() {
    return count == 0 ? 0.0 : totalEnergy / count;
  }

  public double meanCharge() {
    return count == 0 ? 0.0 : totalCharge / count;
  }

  public ChargeHistogram histogram() {
    return new ChargeHistogram(Arrays.stream(chargeBins).boxed().toList());
  }
}
