package io.github.aleksamcode.collider.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.function.UnaryOperator;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ScalingEquationTest {

  private static final ScalingParameters DEFAULTS = ScalingParameters.defaults();

  @Test
  void sigmoidMatchesKnownValues() {
    assertThat(ScalingEquation.sigmoid(0.0)).isEqualTo(0.5);
    assertThat(ScalingEquation.sigmoid(3.0)).isCloseTo(0.95257413, within(1e-8));
    assertThat(ScalingEquation.sigmoid(-1.5)).isCloseTo(0.18242552, within(1e-8));
    assertThat(ScalingEquation.sigmoid(800.0)).isEqualTo(1.0);
    assertThat(ScalingEquation.sigmoid(-800.0)).isEqualTo(0.0);
  }

  @Test
  void bothPenaltiesAtTheirThresholdsGiveOneHalf() {
    // q = k2 and q1 + q2 = k3, so both sigmoids are σ(0) = 0.5.
    assertThat(ScalingEquation.scale(0.5, 0.5, DEFAULTS)).isEqualTo(0.5);
  }

  @Test
  void matchesHandComputedValuesWithDefaultParameters() {
    // q = 0.8, other = 0.4: σ(15 · 0.3) = 0.98901306, σ(15 · 0.2) = 0.95257413
    // scale = 1 − (0.5 · 0.98901306 + 0.5 · 0.95257413) = 0.02920641
    assertThat(ScalingEquation.scale(0.8, 0.4, DEFAULTS)).isCloseTo(0.02920641, within(1e-7));

    // q = 0.4, other = 0.8: σ(15 · −0.1) = 0.18242552, same collision penalty
    // scale = 1 − (0.5 · 0.18242552 + 0.5 · 0.95257413) = 0.43250017
    assertThat(ScalingEquation.scale(0.4, 0.8, DEFAULTS)).isCloseTo(0.43250017, within(1e-7));
  }

  @Test
  void matchesHandComputedValueWithUnevenParameters() {
    ScalingParameters p = new ScalingParameters(0.25, 0.3, 0.9, 2.0, 4.0, 5.25);
    // q = 0.6, other = 0.5: σ(2 · 0.3) = 0.64565631, σ(4 · 0.2) = 0.68997448
    // scale = 1 − (0.25 · 0.64565631 + 0.75 · 0.68997448) = 0.32110506
    assertThat(ScalingEquation.scale(0.6, 0.5, p)).isCloseTo(0.32110506, within(1e-7));
  }

  static Stream<Arguments> singleParameterChanges() {
    return Stream.of(
        change("k1", p -> p.withK1(0.8)),
        change("k2", p -> p.withK2(0.2)),
        change("k3", p -> p.withK3(1.6)),
        change("c1", p -> p.withC1(12.0)),
        change("c2", p -> p.withC2(1.5)));
  }

  private static Arguments change(String name, UnaryOperator<ScalingParameters> change) {
    return Arguments.of(name, change);
  }

  /**
   * The original implementation repeated the first sigmoid in place of the second, so k1, k3 and c2
   * had no effect at all. This test fails for that formula.
   */
  @ParameterizedTest(name = "changing {0} changes the scaling factor")
  @MethodSource("singleParameterChanges")
  void everyParameterAffectsTheResult(String name, UnaryOperator<ScalingParameters> change) {
    ScalingParameters base = new ScalingParameters(0.4, 0.5, 1.0, 5.0, 7.0, 5.25);
    double before = ScalingEquation.scale(0.7, 0.6, base);
    double after = ScalingEquation.scale(0.7, 0.6, change.apply(base));

    assertThat(Math.abs(after - before)).as("effect of %s", name).isGreaterThan(1e-3);
  }

  @Test
  void theOtherParticlesChargeAffectsTheResult() {
    assertThat(ScalingEquation.scale(0.6, 0.1, DEFAULTS))
        .isGreaterThan(ScalingEquation.scale(0.6, 0.9, DEFAULTS));
  }

  @Test
  void scalingFactorIsAlwaysBetweenZeroAndOne() {
    RandomGenerator rng = Rng.create(7);
    for (int i = 0; i < 100_000; i++) {
      ScalingParameters p =
          new ScalingParameters(
              rng.nextDouble(),
              rng.nextDouble(),
              rng.nextDouble() * 2,
              1 + rng.nextDouble() * 50,
              1 + rng.nextDouble() * 50,
              5.25);
      double scale = ScalingEquation.scale(rng.nextDouble(), rng.nextDouble(), p);
      assertThat(scale).isBetween(0.0, 1.0);
    }
  }

  @Test
  void higherChargeIsPenalisedMoreAgainstTheSamePartner() {
    assertThat(ScalingEquation.individualPenalty(0.9, DEFAULTS))
        .isGreaterThan(ScalingEquation.individualPenalty(0.1, DEFAULTS));
  }
}
