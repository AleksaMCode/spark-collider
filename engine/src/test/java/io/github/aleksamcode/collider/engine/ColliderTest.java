package io.github.aleksamcode.collider.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class ColliderTest {

  private static final ScalingParameters DEFAULTS = ScalingParameters.defaults();

  @Test
  void splitsEnergyInProportionToCharge() {
    CollisionOutcome outcome =
        Collider.collide(Particle.of(1.0, 0.8), Particle.of(2.0, 0.4), DEFAULTS);

    // 5.25 · 0.8 / 1.2 = 3.5 and 5.25 · 0.4 / 1.2 = 1.75
    assertThat(outcome.firstSplit()).isCloseTo(3.5, within(1e-12));
    assertThat(outcome.secondSplit()).isCloseTo(1.75, within(1e-12));
  }

  @Test
  void matchesHandComputedOutcome() {
    CollisionOutcome outcome =
        Collider.collide(Particle.of(1.0, 0.8), Particle.of(2.0, 0.4), DEFAULTS);

    assertThat(outcome.firstScale()).isCloseTo(0.02920641, within(1e-7));
    assertThat(outcome.secondScale()).isCloseTo(0.43250017, within(1e-7));
    // 3.5 · 0.02920641 = 0.10222242 and 1.75 · 0.43250017 = 0.75687531
    assertThat(outcome.firstGain()).isCloseTo(0.10222242, within(1e-6));
    assertThat(outcome.secondGain()).isCloseTo(0.75687531, within(1e-6));
    assertThat(outcome.firstAfter().energy()).isCloseTo(1.10222242, within(1e-6));
    assertThat(outcome.secondAfter().energy()).isCloseTo(2.75687531, within(1e-6));
  }

  @Test
  void twoUnchargedParticlesSplitTheEnergyEvenly() {
    CollisionOutcome outcome =
        Collider.collide(Particle.of(0.3, 0.0), Particle.of(0.9, 0.0), DEFAULTS);

    assertThat(outcome.firstSplit()).isEqualTo(2.625);
    assertThat(outcome.secondSplit()).isEqualTo(2.625);
    assertThat(outcome.firstGain()).isEqualTo(outcome.secondGain()).isPositive();
    assertThat(outcome.firstAfter().energy()).isFinite();
    assertThat(outcome.secondAfter().energy()).isFinite();
  }

  @Test
  void anUnchargedParticleGetsNothingFromAChargedOne() {
    CollisionOutcome outcome =
        Collider.collide(Particle.of(1.0, 0.0), Particle.of(1.0, 0.6), DEFAULTS);

    assertThat(outcome.firstSplit()).isZero();
    assertThat(outcome.secondSplit()).isEqualTo(5.25);
    assertThat(outcome.firstAfter().energy()).isEqualTo(1.0);
  }

  @Test
  void chargeNeverChangesAndEnergyNeverDecreases() {
    RandomGenerator rng = Rng.create(11);
    for (int i = 0; i < 100_000; i++) {
      Particle first = Particle.of(rng.nextDouble() * 100, rng.nextDouble());
      Particle second = Particle.of(rng.nextDouble() * 100, rng.nextDouble());

      CollisionOutcome outcome = Collider.collide(first, second, DEFAULTS);

      assertThat(outcome.firstAfter().charge()).isEqualTo(first.charge());
      assertThat(outcome.secondAfter().charge()).isEqualTo(second.charge());
      assertThat(outcome.firstAfter().energy()).isGreaterThanOrEqualTo(first.energy());
      assertThat(outcome.secondAfter().energy()).isGreaterThanOrEqualTo(second.energy());
      assertThat(outcome.firstGain() + outcome.secondGain())
          .isLessThanOrEqualTo(DEFAULTS.collisionEnergy());
    }
  }

  @Test
  void energyIsCappedAtTheLargestDouble() {
    CollisionOutcome outcome =
        Collider.collide(Particle.of(Double.MAX_VALUE, 0.1), Particle.of(1.0, 0.1), DEFAULTS);

    assertThat(outcome.firstAfter().energy()).isEqualTo(Double.MAX_VALUE);
  }
}
