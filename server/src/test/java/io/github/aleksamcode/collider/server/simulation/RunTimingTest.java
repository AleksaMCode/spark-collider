package io.github.aleksamcode.collider.server.simulation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class RunTimingTest {

  private static final Instant BEGUN = Instant.parse("2026-11-30T10:00:00Z");

  @Test
  void runTookTheTimeBetweenItsBeginningAndItsEnd() {
    Instant ended = BEGUN.plusMillis(250);

    RunTiming timing = RunTiming.between(BEGUN, ended);

    assertThat(timing.took()).isEqualTo(Duration.ofMillis(250));
    assertThat(timing.completedAt()).isEqualTo(ended);
  }

  @Test
  void runOnMachineWhoseClockWasSetBackTookNoTime() {
    Instant ended = BEGUN.minusSeconds(30);

    RunTiming timing = RunTiming.between(BEGUN, ended);

    assertThat(timing.took()).isZero();
    assertThat(timing.completedAt()).isEqualTo(ended);
  }

  @Test
  void momentIsKeptToTheMicrosecondAsTheDatabaseKeepsIt() {
    RunTiming timing = new RunTiming(Duration.ZERO, BEGUN.plusNanos(123_456_789));

    assertThat(timing.completedAt()).isEqualTo(BEGUN.plusNanos(123_456_000));
  }

  @Test
  void timingHasToBeComplete() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new RunTiming(Duration.ofMillis(-1), BEGUN))
        .withMessageContaining("took must not be negative");
    assertThatNullPointerException().isThrownBy(() -> new RunTiming(null, BEGUN));
    assertThatNullPointerException().isThrownBy(() -> new RunTiming(Duration.ZERO, null));
  }
}
