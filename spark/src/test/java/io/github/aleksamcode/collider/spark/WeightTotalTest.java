package io.github.aleksamcode.collider.spark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.Test;

class WeightTotalTest {

  @Test
  void ordinaryWeightsKeepTheirTotal() {
    WeightTotal total = WeightTotal.of(1.0, 2.0, 5.0);

    assertThat(total.largest()).isEqualTo(5.0);
    assertThat(total.largest() * total.scaledSum()).isCloseTo(8.0, within(1e-12));
  }

  @Test
  void weightsWhoseSumOverflowsStayFinite() {
    // 1e308 + 1e308 is infinity as a double.
    WeightTotal total = WeightTotal.of(1e308, 1e308, 0.0);

    assertThat(total.largest()).isEqualTo(1e308);
    assertThat(total.scaledSum()).isEqualTo(2.0);
  }

  @Test
  void partitionWithoutWeightHasZeroTotal() {
    assertThat(WeightTotal.of(0.0, 0.0)).isEqualTo(new WeightTotal(0.0, 0.0));
    assertThat(WeightTotal.of()).isEqualTo(new WeightTotal(0.0, 0.0));
  }

  @Test
  void invalidWeightsAreRejected() {
    assertThatIllegalArgumentException().isThrownBy(() -> WeightTotal.of(1.0, -0.5));
    assertThatIllegalArgumentException().isThrownBy(() -> WeightTotal.of(Double.NaN));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> WeightTotal.of(Double.POSITIVE_INFINITY))
        .withMessageContaining("finite");
  }

  @Test
  void commonScaleKeepsProportionsBetweenPartitions() {
    // Totals of 2e308, 1e308 and 5e307: proportions 4 : 2 : 1, none of them a finite double sum.
    List<WeightTotal> totals =
        List.of(WeightTotal.of(1e308, 1e308), WeightTotal.of(1e308), WeightTotal.of(5e307));

    double[] scaled = WeightTotal.onCommonScale(totals);

    assertThat(scaled).containsExactly(new double[] {2.0, 1.0, 0.5}, within(1e-12));
  }

  @Test
  void commonScaleHandlesPartitionsOfVeryDifferentMagnitude() {
    List<WeightTotal> totals = List.of(WeightTotal.of(1e308, 1e308), WeightTotal.of(3.0, 1.0));

    double[] scaled = WeightTotal.onCommonScale(totals);

    assertThat(scaled[0]).isEqualTo(2.0);
    assertThat(scaled[1]).isCloseTo(4e-308, within(1e-320));
  }

  @Test
  void commonScaleOfWeightlessPartitionsIsAllZero() {
    double[] scaled =
        WeightTotal.onCommonScale(List.of(WeightTotal.of(0.0), WeightTotal.of(0.0, 0.0)));

    assertThat(scaled).containsExactly(0.0, 0.0);
  }
}
