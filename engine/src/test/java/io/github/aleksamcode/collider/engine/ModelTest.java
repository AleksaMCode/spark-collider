package io.github.aleksamcode.collider.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

/** Validation and behaviour of the engine's value types. */
class ModelTest {

  @Test
  void particleRejectsValuesOutsideItsRanges() {
    assertThatIllegalArgumentException().isThrownBy(() -> Particle.of(-0.1, 0.5));
    assertThatIllegalArgumentException().isThrownBy(() -> Particle.of(Double.NaN, 0.5));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> Particle.of(Double.POSITIVE_INFINITY, 0.5));
    assertThatIllegalArgumentException().isThrownBy(() -> Particle.of(1.0, -0.01));
    assertThatIllegalArgumentException().isThrownBy(() -> Particle.of(1.0, 1.01));
    assertThatIllegalArgumentException().isThrownBy(() -> Particle.of(1.0, Double.NaN));
  }

  @Test
  void particleCopiesLeaveTheOriginalUnchanged() {
    Particle particle = Particle.of(1.0, 0.5);

    assertThat(particle.withEnergy(3.0)).isEqualTo(Particle.of(3.0, 0.5));
    assertThat(particle.withCharge(0.25)).isEqualTo(Particle.of(1.0, 0.25));
    assertThat(particle.gain(2.0)).isEqualTo(Particle.of(3.0, 0.5));
    assertThat(particle).isEqualTo(Particle.of(1.0, 0.5));
    assertThatIllegalArgumentException().isThrownBy(() -> particle.gain(-1.0));
  }

  @Test
  void scalingParametersRejectValuesOutsideTheirRanges() {
    ScalingParameters defaults = ScalingParameters.defaults();

    assertThatIllegalArgumentException().isThrownBy(() -> defaults.withK1(1.1));
    assertThatIllegalArgumentException().isThrownBy(() -> defaults.withK1(-0.1));
    assertThatIllegalArgumentException().isThrownBy(() -> defaults.withK2(1.5));
    assertThatIllegalArgumentException().isThrownBy(() -> defaults.withK3(2.1));
    assertThatIllegalArgumentException().isThrownBy(() -> defaults.withC1(0.5));
    assertThatIllegalArgumentException().isThrownBy(() -> defaults.withC2(0.0));
    assertThatIllegalArgumentException().isThrownBy(() -> defaults.withC2(Double.NaN));
    assertThatIllegalArgumentException().isThrownBy(() -> defaults.withCollisionEnergy(0.0));
    assertThat(defaults.withK3(2.0).k3()).isEqualTo(2.0);
  }

  @Test
  void configBuilderStartsFromValidDefaults() {
    SimulationConfig config = SimulationConfig.builder().seed(1).build();

    assertThat(config.beamSize()).isEqualTo(50);
    assertThat(config.numberOfSeeds()).isEqualTo(20);
    assertThat(config.selectionWeight()).isEqualTo(new EnergyWeight());
    assertThat(config.decay()).isEqualTo(new MixedDecay(0.1));
    assertThat(config.scaling()).isEqualTo(ScalingParameters.defaults());
    assertThat(config.toBuilder().build()).isEqualTo(config);
    assertThat(config.toBuilder().beamSize(80).build().beamSize()).isEqualTo(80);
  }

  @Test
  void configRejectsInvalidCombinations() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> SimulationConfig.builder().beamSize(10).numberOfSeeds(11).build())
        .withMessageContaining("numberOfSeeds");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> SimulationConfig.builder().beamSize(1).numberOfSeeds(1).build());
    assertThatIllegalArgumentException()
        .isThrownBy(() -> SimulationConfig.builder().numberOfSeeds(0).build());
    assertThatIllegalArgumentException()
        .isThrownBy(() -> SimulationConfig.builder().runs(0).build());
    assertThatIllegalArgumentException()
        .isThrownBy(() -> SimulationConfig.builder().crossingsPerRun(0).build());
    assertThatNullPointerException()
        .isThrownBy(() -> SimulationConfig.builder().decay(null).build());
    assertThatNullPointerException()
        .isThrownBy(() -> SimulationConfig.builder().selectionWeight(null).build());
  }

  @Test
  void fixedSourceCreatesIdenticalParticles() {
    List<Particle> beam = new BeamSource.Fixed(2.0, 0.4).create(25, Rng.create(1));

    assertThat(beam).hasSize(25).containsOnly(Particle.of(2.0, 0.4));
    assertThatIllegalArgumentException().isThrownBy(() -> new BeamSource.Fixed(1.0, 1.5));
  }

  @Test
  void rangedSourceStaysWithinItsRanges() {
    List<Particle> beam = new BeamSource.Ranged(5.0, 8.0, 0.2, 0.3).create(5_000, Rng.create(2));

    assertThat(beam)
        .hasSize(5_000)
        .allSatisfy(particle -> {
          assertThat(particle.energy()).isBetween(5.0, 8.0);
          assertThat(particle.charge()).isBetween(0.2, 0.3);
        });
    assertThat(beam.stream().mapToDouble(Particle::charge).average().orElseThrow())
        .isCloseTo(0.25, within(0.005));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new BeamSource.Ranged(8.0, 5.0, 0.2, 0.3));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new BeamSource.Ranged(5.0, 8.0, 0.3, 0.2));
  }

  @Test
  void rangedSourceNeverReachesItsUpperBounds() {
    // A generator stuck on the largest value nextDouble() can return, 1 - 2^-53. With these
    // bounds, min + that * (max - min) rounds up to exactly max.
    RandomGenerator largest = () -> -1L;
    assertThat(largest.nextDouble()).isEqualTo(Math.nextDown(1.0));
    assertThat(0.5 + largest.nextDouble() * 0.5).isEqualTo(1.0);

    List<Particle> beam = new BeamSource.Ranged(0.5, 1.0, 0.5, 1.0).create(3, largest);

    assertThat(beam).containsOnly(Particle.of(Math.nextDown(1.0), Math.nextDown(1.0)));
  }

  @Test
  void rangedSourceWithEqualBoundsGivesExactlyThatValue() {
    List<Particle> beam = new BeamSource.Ranged(2.0, 2.0, 0.3, 0.3).create(50, Rng.create(3));

    assertThat(beam).containsOnly(Particle.of(2.0, 0.3));
  }

  @Test
  void statisticsSummariseTheBeam() {
    RunStatistics statistics = new RunStatistics(4);
    statistics.add(Particle.of(1.0, 0.0));
    statistics.add(Particle.of(2.0, 0.3));
    statistics.add(Particle.of(6.0, 0.5));
    statistics.add(Particle.of(3.0, 1.0));

    assertThat(statistics.count()).isEqualTo(4);
    assertThat(statistics.totalEnergy()).isEqualTo(12.0);
    assertThat(statistics.meanEnergy()).isEqualTo(3.0);
    assertThat(statistics.maxEnergy()).isEqualTo(6.0);
    assertThat(statistics.meanCharge()).isCloseTo(0.45, within(1e-12));
    // Bins [0, .25), [.25, .5), [.5, .75), [.75, 1]: a charge of exactly 1 is in the last bin.
    assertThat(statistics.histogram().counts()).containsExactly(1L, 1L, 1L, 1L);
  }

  @Test
  void mergedStatisticsEqualStatisticsOverEverything() {
    RandomGenerator rng = Rng.create(3);
    List<Particle> beam = BeamSource.random().create(1_001, rng);
    RunStatistics whole = new RunStatistics(20);
    RunStatistics left = new RunStatistics(20);
    RunStatistics right = new RunStatistics(20);
    for (int i = 0; i < beam.size(); i++) {
      whole.add(beam.get(i));
      (i < 400 ? left : right).add(beam.get(i));
    }

    RunStatistics merged = left.merge(right);

    assertThat(merged.count()).isEqualTo(whole.count());
    assertThat(merged.maxEnergy()).isEqualTo(whole.maxEnergy());
    assertThat(merged.totalEnergy()).isCloseTo(whole.totalEnergy(), within(1e-9));
    assertThat(merged.meanCharge()).isCloseTo(whole.meanCharge(), within(1e-12));
    assertThat(merged.histogram()).isEqualTo(whole.histogram());
    assertThat(merged.histogram().total()).isEqualTo(1_001);
  }

  @Test
  void emptyStatisticsReportZeros() {
    RunStatistics statistics = new RunStatistics(20);

    assertThat(statistics.meanEnergy()).isZero();
    assertThat(statistics.meanCharge()).isZero();
    assertThat(statistics.histogram().total()).isZero();
  }

  @Test
  void reservoirKeepsEverythingUntilItIsFull() {
    Reservoir<Integer> reservoir = new Reservoir<>(10);
    RandomGenerator rng = Rng.create(4);

    for (int i = 0; i < 7; i++) {
      reservoir.add(i, rng);
    }

    assertThat(reservoir.items()).containsExactly(0, 1, 2, 3, 4, 5, 6);
    assertThat(reservoir.seen()).isEqualTo(7);
  }

  @Test
  void reservoirSamplesUniformly() {
    RandomGenerator rng = Rng.create(5);
    int[] hits = new int[20];

    for (int trial = 0; trial < 20_000; trial++) {
      Reservoir<Integer> reservoir = new Reservoir<>(5);
      for (int i = 0; i < 20; i++) {
        reservoir.add(i, rng);
      }
      assertThat(reservoir.items()).hasSize(5).doesNotHaveDuplicates();
      reservoir.items().forEach(item -> hits[item]++);
    }

    // Each of the 20 items should be kept in a quarter of the trials: 5,000 times.
    for (int count : hits) {
      assertThat(count).isBetween(4_700, 5_300);
    }
  }

  @Test
  void mergedReservoirsSampleUniformlyAcrossBothInputs() {
    RandomGenerator rng = Rng.create(6);
    int[] hits = new int[40];

    for (int trial = 0; trial < 20_000; trial++) {
      // Uneven inputs: 30 items on one side and 10 on the other.
      Reservoir<Integer> large = new Reservoir<>(4);
      Reservoir<Integer> small = new Reservoir<>(4);
      for (int i = 0; i < 30; i++) {
        large.add(i, rng);
      }
      for (int i = 30; i < 40; i++) {
        small.add(i, rng);
      }
      Reservoir<Integer> merged = large.merge(small, rng);
      assertThat(merged.seen()).isEqualTo(40);
      assertThat(merged.items()).hasSize(4).doesNotHaveDuplicates();
      merged.items().forEach(item -> hits[item]++);
    }

    // Each of the 40 items should be kept in a tenth of the trials: 2,000 times.
    for (int count : hits) {
      assertThat(count).isBetween(1_800, 2_200);
    }
  }

  @Test
  void mergingSmallReservoirsKeepsEverything() {
    RandomGenerator rng = Rng.create(7);
    Reservoir<Integer> first = new Reservoir<>(10);
    Reservoir<Integer> second = new Reservoir<>(10);
    first.add(1, rng);
    first.add(2, rng);
    second.add(3, rng);

    assertThat(first.merge(second, rng).items()).containsExactlyInAnyOrder(1, 2, 3);
    assertThat(first.merge(new Reservoir<>(10), rng).items()).containsExactlyInAnyOrder(1, 2);
  }

  @Test
  void randomStreamsAreReproducibleAndDistinct() {
    assertThat(Rng.forStream(42, 1, 2).nextLong()).isEqualTo(Rng.forStream(42, 1, 2).nextLong());
    assertThat(Rng.forStream(42, 1, 2).nextLong()).isNotEqualTo(Rng.forStream(42, 2, 1).nextLong());
    assertThat(Rng.forStream(42, 1, 2).nextLong()).isNotEqualTo(Rng.forStream(43, 1, 2).nextLong());
    assertThat(Rng.forStream(42, 1).nextLong()).isNotEqualTo(Rng.forStream(42, 1, 0).nextLong());
  }
}
