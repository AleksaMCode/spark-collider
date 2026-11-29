package io.github.aleksamcode.collider.engine;

import java.io.Serializable;
import java.util.Objects;
import java.util.OptionalLong;

/**
 * Everything that defines a simulation. Two simulations with equal configurations produce exactly
 * the same results.
 *
 * @param beamSize number of particles in the beam, at least 2
 * @param numberOfSeeds particles selected to seed the next run, between 1 and {@code beamSize}
 * @param runs number of runs, at least 1
 * @param crossingsPerRun bunch crossings in each run, at least 1
 * @param selectionWeight how strongly each particle is favoured when seeds are selected
 * @param decay how seeds become the next beam
 * @param scaling collision and scaling-equation parameters
 * @param source where the first beam comes from
 * @param seed seed of every random choice in the simulation
 */
public record SimulationConfig(
    int beamSize,
    int numberOfSeeds,
    int runs,
    int crossingsPerRun,
    SelectionWeight selectionWeight,
    Decay decay,
    ScalingParameters scaling,
    BeamSource source,
    long seed)
    implements Serializable {

  public SimulationConfig {
    Checks.atLeast("beamSize", beamSize, 2);
    Checks.atLeast("numberOfSeeds", numberOfSeeds, 1);
    if (numberOfSeeds > beamSize) {
      throw new IllegalArgumentException(
          "numberOfSeeds must be <= beamSize (" + beamSize + ") but was " + numberOfSeeds);
    }
    Checks.atLeast("runs", runs, 1);
    Checks.atLeast("crossingsPerRun", crossingsPerRun, 1);
    Objects.requireNonNull(selectionWeight, "selectionWeight");
    Objects.requireNonNull(decay, "decay");
    Objects.requireNonNull(scaling, "scaling");
    Objects.requireNonNull(source, "source");
  }

  /** A builder preloaded with the default simulation. */
  public static Builder builder() {
    return new Builder();
  }

  /** A builder preloaded with this configuration, for changing a few values. */
  public Builder toBuilder() {
    return new Builder()
        .beamSize(beamSize)
        .numberOfSeeds(numberOfSeeds)
        .runs(runs)
        .crossingsPerRun(crossingsPerRun)
        .selectionWeight(selectionWeight)
        .decay(decay)
        .scaling(scaling)
        .source(source)
        .seed(seed);
  }

  /** Builds a {@link SimulationConfig}, starting from the default simulation. */
  public static final class Builder {

    private int beamSize = 50;
    private int numberOfSeeds = 20;
    private int runs = 5;
    private int crossingsPerRun = 20;
    private SelectionWeight selectionWeight = new EnergyWeight();
    private Decay decay = new MixedDecay(0.1);
    private ScalingParameters scaling = ScalingParameters.defaults();
    private BeamSource source = BeamSource.random();
    private OptionalLong seed = OptionalLong.empty();

    private Builder() {}

    public Builder beamSize(int value) {
      this.beamSize = value;
      return this;
    }

    public Builder numberOfSeeds(int value) {
      this.numberOfSeeds = value;
      return this;
    }

    public Builder runs(int value) {
      this.runs = value;
      return this;
    }

    public Builder crossingsPerRun(int value) {
      this.crossingsPerRun = value;
      return this;
    }

    public Builder selectionWeight(SelectionWeight value) {
      this.selectionWeight = value;
      return this;
    }

    public Builder decay(Decay value) {
      this.decay = value;
      return this;
    }

    public Builder scaling(ScalingParameters value) {
      this.scaling = value;
      return this;
    }

    public Builder source(BeamSource value) {
      this.source = value;
      return this;
    }

    public Builder seed(long value) {
      this.seed = OptionalLong.of(value);
      return this;
    }

    /** Builds the configuration. Without an explicit seed, a random one is chosen. */
    public SimulationConfig build() {
      long actualSeed = seed.orElseGet(Rng::randomSeed);
      return new SimulationConfig(
          beamSize,
          numberOfSeeds,
          runs,
          crossingsPerRun,
          selectionWeight,
          decay,
          scaling,
          source,
          actualSeed);
    }
  }
}
