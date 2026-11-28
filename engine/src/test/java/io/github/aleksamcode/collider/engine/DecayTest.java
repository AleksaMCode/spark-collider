package io.github.aleksamcode.collider.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DecayTest {

  private static final List<Particle> SEEDS =
      List.of(Particle.of(10.0, 0.1), Particle.of(20.0, 0.5), Particle.of(30.0, 0.9));

  private static final Set<Double> SEED_ENERGIES = Set.of(10.0, 20.0, 30.0);
  private static final Set<Double> SEED_CHARGES = Set.of(0.1, 0.5, 0.9);

  @ParameterizedTest
  @ValueSource(ints = {0, 1, 2, 7, 100, 101})
  void everyModeCreatesExactlyTheRequestedNumberOfParticles(int beamSize) {
    for (DecayMode mode : DecayMode.values()) {
      List<Particle> beam = mode.createDecay(0.5).decay(SEEDS, beamSize, Rng.create(1));
      assertThat(beam).as("%s", mode).hasSize(beamSize);
    }
  }

  @Test
  void everyModeRejectsAnEmptySeedList() {
    for (DecayMode mode : DecayMode.values()) {
      assertThatIllegalArgumentException()
          .isThrownBy(() -> mode.createDecay(0.5).decay(List.of(), 10, Rng.create(1)));
    }
  }

  @Test
  void identicalDecayCreatesPairsOfCopiesOfSeeds() {
    List<Particle> beam = new IdenticalDecay().decay(SEEDS, 1_000, Rng.create(2));

    assertThat(beam).isSubsetOf(SEEDS);
    assertThat(Set.copyOf(beam)).containsExactlyInAnyOrderElementsOf(SEEDS);
    for (int i = 0; i < beam.size(); i += 2) {
      assertThat(beam.get(i)).isEqualTo(beam.get(i + 1));
    }
  }

  @Test
  void fluctuationRateZeroBehavesLikeIdenticalDecay() {
    List<Particle> beam = new FluctuationDecay(0.0).decay(SEEDS, 1_000, Rng.create(3));

    assertThat(beam).isSubsetOf(SEEDS);
  }

  @Test
  void fluctuationRateOneChangesExactlyOneQuantumNumberOfEveryParticle() {
    List<Particle> beam = new FluctuationDecay(1.0).decay(SEEDS, 2_000, Rng.create(4));

    int energyChanges = 0;
    for (Particle particle : beam) {
      boolean energyKept = SEED_ENERGIES.contains(particle.energy());
      boolean chargeKept = SEED_CHARGES.contains(particle.charge());
      assertThat(energyKept ^ chargeKept).isTrue();
      assertThat(particle.energy()).isBetween(0.0, 30.0);
      if (!energyKept) {
        energyChanges++;
      }
    }
    // Energy and charge are equally likely to fluctuate.
    assertThat(energyChanges).isBetween(850, 1_150);
  }

  @Test
  void fluctuationHappensAtTheConfiguredRate() {
    List<Particle> beam = new FluctuationDecay(0.2).decay(SEEDS, 20_000, Rng.create(5));

    long changed = beam.stream().filter(particle -> !SEEDS.contains(particle)).count();

    assertThat(changed).isBetween(3_600L, 4_400L);
  }

  @Test
  void pairProductionMixesTheQuantumNumbersOfTwoSeeds() {
    List<Particle> beam = new PairProduction().decay(SEEDS, 2_000, Rng.create(6));

    assertThat(beam)
        .allSatisfy(particle -> {
          assertThat(SEED_ENERGIES).contains(particle.energy());
          assertThat(SEED_CHARGES).contains(particle.charge());
        });
    // Mixing produces combinations that no seed has, such as (10.0, 0.9).
    assertThat(beam.stream().filter(particle -> !SEEDS.contains(particle))).hasSizeGreaterThan(500);
  }

  @Test
  void pairProductionWorksWithOneSeed() {
    List<Particle> one = List.of(Particle.of(5.0, 0.3));

    List<Particle> beam = new PairProduction().decay(one, 11, Rng.create(7));

    assertThat(beam).hasSize(11).containsOnly(Particle.of(5.0, 0.3));
  }

  @Test
  void mixedDecayResolvesToEachOfTheThreeModes() {
    MixedDecay mixed = new MixedDecay(0.25);
    RandomGenerator rng = Rng.create(8);

    Set<DecayMode> resolved =
        java.util.stream.Stream.generate(() -> mixed.resolve(rng).mode())
            .limit(200)
            .collect(Collectors.toCollection(() -> EnumSet.noneOf(DecayMode.class)));

    assertThat(resolved)
        .containsExactlyInAnyOrder(
            DecayMode.IDENTICAL, DecayMode.FLUCTUATION, DecayMode.PAIR_PRODUCTION);
    assertThat(mixed.resolve(Rng.create(0)).resolve(rng).mode()).isNotEqualTo(DecayMode.MIXED);
  }

  @Test
  void mixedDecayPassesItsFluctuationRateOn() {
    MixedDecay mixed = new MixedDecay(0.25);
    RandomGenerator rng = Rng.create(9);

    for (int i = 0; i < 100; i++) {
      if (mixed.resolve(rng) instanceof FluctuationDecay fluctuation) {
        assertThat(fluctuation.fluctuationRate()).isEqualTo(0.25);
        return;
      }
    }
    throw new AssertionError("Fluctuation decay was never chosen");
  }

  @Test
  void decayModesMapToTheirCommandLineCodes() {
    assertThat(DecayMode.fromCode(1)).isEqualTo(DecayMode.IDENTICAL);
    assertThat(DecayMode.fromCode(2)).isEqualTo(DecayMode.FLUCTUATION);
    assertThat(DecayMode.fromCode(3)).isEqualTo(DecayMode.PAIR_PRODUCTION);
    assertThat(DecayMode.fromCode(-1)).isEqualTo(DecayMode.MIXED);
    assertThatIllegalArgumentException().isThrownBy(() -> DecayMode.fromCode(0));
    for (DecayMode mode : DecayMode.values()) {
      assertThat(mode.createDecay(0.1).mode()).isEqualTo(mode);
    }
  }

  @Test
  void fluctuationRateMustBeBetweenZeroAndOne() {
    assertThatIllegalArgumentException().isThrownBy(() -> new FluctuationDecay(-0.1));
    assertThatIllegalArgumentException().isThrownBy(() -> new FluctuationDecay(1.1));
    assertThatIllegalArgumentException().isThrownBy(() -> new MixedDecay(Double.NaN));
  }
}
