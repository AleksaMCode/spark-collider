package io.github.aleksamcode.collider.bench;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ExecutorCoresTest {

  private static final Duration LONG = Duration.ofSeconds(30);

  @Test
  void returnsAtOnceWhenTheCoresAreThere() {
    AtomicInteger asked = new AtomicInteger();

    ExecutorCores.await(
        () -> {
          asked.incrementAndGet();
          return 4;
        },
        4,
        LONG);

    assertThat(asked).hasValue(1);
  }

  @Test
  void waitsForExecutorsThatAreStillComing() {
    AtomicInteger asked = new AtomicInteger();

    // Two cores at first, and all four from the third time of asking.
    assertThatCode(() -> ExecutorCores.await(() -> asked.incrementAndGet() < 3 ? 2 : 4, 4, LONG))
        .doesNotThrowAnyException();
    assertThat(asked).hasValue(3);
  }

  @Test
  void failsWhenTheCoresDoNotComeInTime() {
    assertThatIllegalStateException()
        .isThrownBy(() -> ExecutorCores.await(() -> 2, 4, Duration.ofMillis(300)))
        .withMessageContaining("4 cores")
        .withMessageContaining("2 were there")
        .withMessageContaining("0.3 seconds");
  }

  @Test
  void interruptedWaitFailsAndStaysInterrupted() {
    Thread.currentThread().interrupt();

    assertThatIllegalStateException()
        .isThrownBy(() -> ExecutorCores.await(() -> 2, 4, LONG))
        .withMessageContaining("Interrupted");
    assertThat(Thread.interrupted()).isTrue();
  }
}
