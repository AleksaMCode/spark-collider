package io.github.aleksamcode.collider.server.simulation;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.github.aleksamcode.collider.engine.BeamSource;
import io.github.aleksamcode.collider.engine.Decay;
import io.github.aleksamcode.collider.engine.EnergyWeight;
import io.github.aleksamcode.collider.engine.FluctuationDecay;
import io.github.aleksamcode.collider.engine.IdenticalDecay;
import io.github.aleksamcode.collider.engine.MixedDecay;
import io.github.aleksamcode.collider.engine.ScalingParameters;
import io.github.aleksamcode.collider.engine.SelectionWeight;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import java.util.Objects;

/**
 * The settings of a simulation in a form that can be written as JSON: stored in the database, and
 * later sent to and from the browser.
 *
 * <p>The engine's own configuration holds strategy objects, which have no JSON form. Here every
 * choice between strategies is a small object with a {@code type} and only the values that type
 * needs, for example {@code {"type": "FLUCTUATION", "fluctuationRate": 0.1}}.
 *
 * @param beamSize number of particles in the beam
 * @param numberOfSeeds particles selected to seed the next run
 * @param runs number of runs asked for
 * @param crossingsPerRun bunch crossings in each run
 * @param decay how seeds become the next beam
 * @param scaling collision and scaling-equation parameters
 * @param source where the first beam comes from
 * @param selection how strongly each particle is favoured when seeds are selected
 * @param seed seed of every random choice in the simulation
 */
public record SimulationSpec(
    int beamSize,
    int numberOfSeeds,
    int runs,
    int crossingsPerRun,
    DecaySpec decay,
    ScalingSpec scaling,
    SourceSpec source,
    SelectionKind selection,
    long seed) {

  /** Checks that every part is present. The values are checked by {@link #toConfig()}. */
  public SimulationSpec {
    Objects.requireNonNull(decay, "decay");
    Objects.requireNonNull(scaling, "scaling");
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(selection, "selection");
  }

  /**
   * The engine configuration these settings describe.
   *
   * @throws IllegalArgumentException if a value is outside its allowed range
   */
  public SimulationConfig toConfig() {
    return SimulationConfig.builder()
        .beamSize(beamSize)
        .numberOfSeeds(numberOfSeeds)
        .runs(runs)
        .crossingsPerRun(crossingsPerRun)
        .decay(decay.toDecay())
        .scaling(scaling.toParameters())
        .source(source.toSource())
        .selectionWeight(selection.toWeight())
        .seed(seed)
        .build();
  }

  /**
   * Describes an engine configuration.
   *
   * @throws IllegalArgumentException if the configuration uses a selection weight that has no name
   *     here, such as one written for a test
   */
  public static SimulationSpec from(SimulationConfig config) {
    return new SimulationSpec(
        config.beamSize(),
        config.numberOfSeeds(),
        config.runs(),
        config.crossingsPerRun(),
        DecaySpec.from(config.decay()),
        ScalingSpec.from(config.scaling()),
        SourceSpec.from(config.source()),
        SelectionKind.from(config.selectionWeight()),
        config.seed());
  }

  /** How seeds become the next beam. */
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
  @JsonSubTypes({
    @JsonSubTypes.Type(value = DecaySpec.Identical.class, name = "IDENTICAL"),
    @JsonSubTypes.Type(value = DecaySpec.Fluctuation.class, name = "FLUCTUATION"),
    @JsonSubTypes.Type(value = DecaySpec.PairProduction.class, name = "PAIR_PRODUCTION"),
    @JsonSubTypes.Type(value = DecaySpec.Mixed.class, name = "MIXED")
  })
  public sealed interface DecaySpec {

    /** The engine strategy this describes. */
    Decay toDecay();

    /** Describes an engine strategy. */
    static DecaySpec from(Decay decay) {
      return switch (decay) {
        case IdenticalDecay _ -> new Identical();
        case FluctuationDecay fluctuation -> new Fluctuation(fluctuation.fluctuationRate());
        case io.github.aleksamcode.collider.engine.PairProduction _ -> new PairProduction();
        case MixedDecay mixed -> new Mixed(mixed.fluctuationRate());
      };
    }

    /** A seed decays into two particles identical to itself. */
    record Identical() implements DecaySpec {
      @Override
      public Decay toDecay() {
        return new IdenticalDecay();
      }
    }

    /** A seed decays into two particles, each of which may fluctuate. */
    record Fluctuation(double fluctuationRate) implements DecaySpec {
      @Override
      public Decay toDecay() {
        return new FluctuationDecay(fluctuationRate);
      }
    }

    /** Two seeds are combined into particles with a mix of their quantum numbers. */
    record PairProduction() implements DecaySpec {
      @Override
      public Decay toDecay() {
        return new io.github.aleksamcode.collider.engine.PairProduction();
      }
    }

    /** One of the other three modes is chosen at random for each run. */
    record Mixed(double fluctuationRate) implements DecaySpec {
      @Override
      public Decay toDecay() {
        return new MixedDecay(fluctuationRate);
      }
    }
  }

  /** Where the first beam comes from. */
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
  @JsonSubTypes({
    @JsonSubTypes.Type(value = SourceSpec.Fixed.class, name = "FIXED"),
    @JsonSubTypes.Type(value = SourceSpec.Ranged.class, name = "RANGED")
  })
  public sealed interface SourceSpec {

    /** The engine beam source this describes. */
    BeamSource toSource();

    /** Describes an engine beam source. */
    static SourceSpec from(BeamSource source) {
      return switch (source) {
        case BeamSource.Fixed fixed -> new Fixed(fixed.energy(), fixed.charge());
        case BeamSource.Ranged ranged ->
            new Ranged(
                ranged.minEnergy(), ranged.maxEnergy(), ranged.minCharge(), ranged.maxCharge());
      };
    }

    /** Every particle starts with the same energy and charge. */
    record Fixed(double energy, double charge) implements SourceSpec {
      @Override
      public BeamSource toSource() {
        return new BeamSource.Fixed(energy, charge);
      }
    }

    /** Energy and charge are drawn at random from ranges. */
    record Ranged(double minEnergy, double maxEnergy, double minCharge, double maxCharge)
        implements SourceSpec {
      @Override
      public BeamSource toSource() {
        return new BeamSource.Ranged(minEnergy, maxEnergy, minCharge, maxCharge);
      }
    }
  }

  /**
   * Parameters of a collision and of the scaling equation; see the engine's {@link
   * ScalingParameters}.
   */
  public record ScalingSpec(
      double k1, double k2, double k3, double c1, double c2, double collisionEnergy) {

    /** The engine parameters this describes. */
    public ScalingParameters toParameters() {
      return new ScalingParameters(k1, k2, k3, c1, c2, collisionEnergy);
    }

    /** Describes engine parameters. */
    public static ScalingSpec from(ScalingParameters parameters) {
      return new ScalingSpec(
          parameters.k1(),
          parameters.k2(),
          parameters.k3(),
          parameters.c1(),
          parameters.c2(),
          parameters.collisionEnergy());
    }
  }

  /** The selection strategies that can be chosen by name. */
  public enum SelectionKind {
    /** A particle is favoured in proportion to its energy. */
    ENERGY;

    /** The engine strategy this names. */
    public SelectionWeight toWeight() {
      return new EnergyWeight();
    }

    /** Names an engine strategy. */
    public static SelectionKind from(SelectionWeight weight) {
      if (weight instanceof EnergyWeight) {
        return ENERGY;
      }
      throw new IllegalArgumentException(
          "The selection weight " + weight.getClass().getName() + " has no name to store it by");
    }
  }
}
