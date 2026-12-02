package io.github.aleksamcode.collider.bench;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class ArgumentsTest {

  @Test
  void readsSettingsByName() {
    Arguments arguments = Arguments.parse("mode=threads", "units=1, 2,4", "timedRuns=7");

    assertThat(arguments.text("mode")).isEqualTo("threads");
    assertThat(arguments.numbers("units")).containsExactly(1, 2, 4);
    assertThat(arguments.number("timedRuns", 5)).isEqualTo(7);
    assertThat(arguments.number("warmUpRuns", 2)).isEqualTo(2);
  }

  @Test
  void keepsWhatComesAfterTheFirstEqualsSign() {
    assertThat(Arguments.parse("master=spark://host:7077?a=b").text("master"))
        .isEqualTo("spark://host:7077?a=b");
  }

  @Test
  void givesEverySettingInTheOrderGiven() {
    assertThat(Arguments.parse("b=2", "a=1").all().keySet()).containsExactly("b", "a");
  }

  @Test
  void refusesWhatIsNotNameAndValue() {
    assertThatIllegalArgumentException().isThrownBy(() -> Arguments.parse("threads"));
    assertThatIllegalArgumentException().isThrownBy(() -> Arguments.parse("=threads"));
  }

  @Test
  void saysWhichSettingIsMissing() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> Arguments.parse().text("folder"))
        .withMessageContaining("folder");
  }
}
