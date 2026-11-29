package io.github.aleksamcode.collider.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class SelectionTest {

  /** The example table from the README. */
  private static final double[] ENERGIES = {0.1, 0.5, 0.7, 0.3, 0.9};

  @Test
  void cumulativeProbabilitiesMatchTheReadmeExample() {
    CumulativeDistribution distribution = CumulativeDistribution.of(ENERGIES);

    assertThat(distribution.total()).isCloseTo(2.5, within(1e-12));
    assertThat(distribution.cumulativeProbability(0)).isCloseTo(0.04, within(1e-12));
    assertThat(distribution.cumulativeProbability(1)).isCloseTo(0.24, within(1e-12));
    assertThat(distribution.cumulativeProbability(2)).isCloseTo(0.52, within(1e-12));
    assertThat(distribution.cumulativeProbability(3)).isCloseTo(0.64, within(1e-12));
    assertThat(distribution.cumulativeProbability(4)).isEqualTo(1.0);
  }

  @Test
  void picksTheParticleWhoseRangeContainsTheRandomValue() {
    CumulativeDistribution distribution = CumulativeDistribution.of(ENERGIES);

    assertThat(distribution.pick(0.30)).isEqualTo(2);
    assertThat(distribution.pick(0.0)).isEqualTo(0);
    assertThat(distribution.pick(0.039)).isEqualTo(0);
    assertThat(distribution.pick(0.041)).isEqualTo(1);
    assertThat(distribution.pick(0.63)).isEqualTo(3);
    assertThat(distribution.pick(0.65)).isEqualTo(4);
    assertThat(distribution.pick(0.999999)).isEqualTo(4);
  }

  @Test
  void selectionFrequenciesMatchEnergyProportions() {
    CumulativeDistribution distribution = CumulativeDistribution.of(ENERGIES);
    RandomGenerator rng = Rng.create(2026);
    int draws = 500_000;
    int[] hits = new int[ENERGIES.length];

    for (int i = 0; i < draws; i++) {
      hits[distribution.pick(rng)]++;
    }

    for (int i = 0; i < ENERGIES.length; i++) {
      double expected = ENERGIES[i] / 2.5;
      // The standard error is below 0.0007 here, so 0.005 is more than seven of them.
      assertThat((double) hits[i] / draws)
          .as("frequency of particle %d", i)
          .isCloseTo(expected, within(0.005));
    }
  }

  @Test
  void particleWithoutEnergyIsNeverSelected() {
    CumulativeDistribution distribution = CumulativeDistribution.of(0.0, 1.0, 0.0, 2.0, 0.0);
    RandomGenerator rng = Rng.create(5);

    for (int i = 0; i < 10_000; i++) {
      assertThat(distribution.pick(rng)).isIn(1, 3);
    }
    assertThat(distribution.pick(0.0)).isEqualTo(1);
  }

  @Test
  void allZeroEnergiesFallBackToUniformChoice() {
    CumulativeDistribution distribution = CumulativeDistribution.of(new double[4]);
    RandomGenerator rng = Rng.create(6);
    int[] hits = new int[4];

    for (int i = 0; i < 40_000; i++) {
      hits[distribution.pick(rng)]++;
    }

    for (int count : hits) {
      assertThat(count).isBetween(9_000, 11_000);
    }
  }

  @Test
  void weightsWhoseSumOverflowsKeepTheirProportions() {
    CumulativeDistribution distribution =
        CumulativeDistribution.of(Double.MAX_VALUE, Double.MAX_VALUE, 0.0);

    assertThat(distribution.total()).isInfinite();
    assertThat(distribution.cumulativeProbability(0)).isEqualTo(0.5);
    assertThat(distribution.cumulativeProbability(1)).isEqualTo(1.0);
    assertThat(distribution.cumulativeProbability(2)).isEqualTo(1.0);
    assertThat(distribution.pick(0.1)).isEqualTo(0);
    assertThat(distribution.pick(0.9)).isEqualTo(1);
    assertThat(distribution.pick(Math.nextDown(1.0))).isEqualTo(1);
  }

  @Test
  void overflowingWeightsAreSelectedInProportion() {
    // Three parts to one, with a sum far beyond the largest double.
    CumulativeDistribution distribution =
        CumulativeDistribution.of(Double.MAX_VALUE, Double.MAX_VALUE / 3, 0.0);
    RandomGenerator rng = Rng.create(7);
    int draws = 200_000;
    int[] hits = new int[3];

    for (int i = 0; i < draws; i++) {
      hits[distribution.pick(rng)]++;
    }

    assertThat((double) hits[0] / draws).isCloseTo(0.75, within(0.005));
    assertThat((double) hits[1] / draws).isCloseTo(0.25, within(0.005));
    assertThat(hits[2]).isZero();
  }

  @Test
  void tinyWeightsDoNotLoseTheirRangeToRounding() {
    // 0.75 * Double.MIN_VALUE rounds up to Double.MIN_VALUE, the whole running sum.
    CumulativeDistribution distribution = CumulativeDistribution.of(Double.MIN_VALUE, 0.0);

    assertThat(distribution.pick(0.0)).isEqualTo(0);
    assertThat(distribution.pick(0.75)).isEqualTo(0);
    assertThat(distribution.pick(Math.nextDown(1.0))).isEqualTo(0);
  }

  @Test
  void zeroWeightEntriesAreNeverPickedAtAnyScale() {
    RandomGenerator rng = Rng.create(11);
    double[] scales = {Double.MIN_VALUE, 1e-300, 1.0, 1e300, Double.MAX_VALUE};

    for (int trial = 0; trial < 20_000; trial++) {
      double scale = scales[rng.nextInt(scales.length)];
      double[] weights = new double[1 + rng.nextInt(8)];
      for (int i = 0; i < weights.length; i++) {
        // A fraction of the scale, so the largest scale cannot overflow.
        weights[i] = rng.nextBoolean() ? 0.0 : scale * ((1 + rng.nextInt(4)) / 4.0);
      }
      weights[rng.nextInt(weights.length)] = scale;
      CumulativeDistribution distribution = CumulativeDistribution.of(weights);

      double[] probes = {0.0, rng.nextDouble(), 0.5, 0.75, Math.nextDown(1.0)};
      for (double u : probes) {
        assertThat(weights[distribution.pick(u)]).isPositive();
      }
    }
  }

  @Test
  void pickRejectsValuesOutsideZeroToOne() {
    CumulativeDistribution distribution = CumulativeDistribution.of(1.0, 0.0);

    assertThatIllegalArgumentException().isThrownBy(() -> distribution.pick(1.0));
    assertThatIllegalArgumentException().isThrownBy(() -> distribution.pick(-0.1));
    assertThatIllegalArgumentException().isThrownBy(() -> distribution.pick(Double.NaN));
  }

  @Test
  void rejectsEmptyAndNegativeWeights() {
    assertThatIllegalArgumentException().isThrownBy(() -> CumulativeDistribution.of(new double[0]));
    assertThatIllegalArgumentException().isThrownBy(() -> CumulativeDistribution.of(1.0, -0.5));
  }

  @Test
  void drawsWithReplacementAndOnlyFromTheBeam() {
    List<Particle> beam =
        List.of(Particle.of(1.0, 0.1), Particle.of(1000.0, 0.5), Particle.of(1.0, 0.9));

    List<Particle> seeds = WeightedSelection.draw(beam, new EnergyWeight(), 300, Rng.create(8));

    assertThat(seeds).hasSize(300).isSubsetOf(beam);
    // The dominant particle is selected many times over: selection is with replacement.
    assertThat(seeds.stream().filter(beam.get(1)::equals)).hasSizeGreaterThan(280);
  }

  @Test
  void selectionDoesNotChangeEnergies() {
    List<Particle> beam = List.of(Particle.of(0.1, 0.1), Particle.of(0.9, 0.9));

    List<Particle> seeds = WeightedSelection.draw(beam, new EnergyWeight(), 50, Rng.create(9));

    assertThat(seeds).extracting(Particle::energy).containsOnly(0.1, 0.9);
  }

  @Test
  void energyWeightIsTheParticlesEnergy() {
    assertThat(new EnergyWeight().weight(Particle.of(7.5, 0.2))).isEqualTo(7.5);
  }

  @Test
  void selectionFollowsTheWeightNotTheEnergy() {
    // Equal weights: the particle with almost all the energy is drawn about a third of the time.
    List<Particle> beam =
        List.of(Particle.of(1.0, 0.1), Particle.of(1000.0, 0.5), Particle.of(1.0, 0.9));
    SelectionWeight uniform = particle -> 1.0;

    List<Particle> drawn = WeightedSelection.draw(beam, uniform, 30_000, Rng.create(10));

    assertThat(drawn.stream().filter(beam.get(1)::equals)).hasSizeBetween(9_500, 10_500);
  }

  @Test
  void particlesWithZeroWeightAreNeverDrawn() {
    List<Particle> beam =
        List.of(Particle.of(5.0, 0.1), Particle.of(5.0, 0.5), Particle.of(5.0, 0.9));
    SelectionWeight highChargeOnly = particle -> particle.charge() > 0.8 ? 1.0 : 0.0;

    List<Particle> drawn = WeightedSelection.draw(beam, highChargeOnly, 500, Rng.create(11));

    assertThat(drawn).containsOnly(beam.get(2));
  }

  @Test
  void invalidWeightsAreRejected() {
    List<Particle> beam = List.of(Particle.of(1.0, 0.1), Particle.of(2.0, 0.5));

    assertThatIllegalArgumentException()
        .isThrownBy(() -> WeightedSelection.draw(beam, particle -> -1.0, 1, Rng.create(1)));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> WeightedSelection.draw(beam, particle -> Double.NaN, 1, Rng.create(1)));
  }
}
