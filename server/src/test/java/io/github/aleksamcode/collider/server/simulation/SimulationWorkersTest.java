package io.github.aleksamcode.collider.server.simulation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(30)
class SimulationWorkersTest {

  private static final Duration PATIENT = Duration.ofSeconds(20);

  @Test
  void singleWorkerRunsWorkOneAtTimeInTheOrderItArrived() throws InterruptedException {
    List<String> log = new CopyOnWriteArrayList<>();
    CountDownLatch firstMayEnd = new CountDownLatch(1);
    CountDownLatch allDone = new CountDownLatch(3);
    try (SimulationWorkers workers = new SimulationWorkers(1, PATIENT)) {
      workers.execute(() -> {
        log.add("first on " + Thread.currentThread().getName());
        await(firstMayEnd);
        log.add("first ends");
        allDone.countDown();
      });
      workers.execute(() -> {
        log.add("second");
        allDone.countDown();
      });
      workers.execute(() -> {
        log.add("third");
        allDone.countDown();
      });

      firstMayEnd.countDown();
      assertThat(allDone.await(10, TimeUnit.SECONDS)).isTrue();
    }

    assertThat(log).containsExactly("first on simulation-1", "first ends", "second", "third");
  }

  @Test
  void severalWorkersRunWorkAtTheSameTime() throws InterruptedException {
    CountDownLatch bothRunning = new CountDownLatch(2);
    CountDownLatch mayEnd = new CountDownLatch(1);
    try (SimulationWorkers workers = new SimulationWorkers(2, PATIENT)) {
      for (int i = 0; i < 2; i++) {
        workers.execute(() -> {
          bothRunning.countDown();
          await(mayEnd);
        });
      }

      // Neither could count down while the other holds the only thread.
      assertThat(bothRunning.await(10, TimeUnit.SECONDS)).isTrue();
      mayEnd.countDown();
    }
  }

  // Closing is what is being tested, so it is done by hand at the point being checked.
  @SuppressWarnings("PMD.CloseResource")
  @Test
  void closingWaitsForRunningWorkAndDropsWhatComesAfter() throws InterruptedException {
    AtomicBoolean finished = new AtomicBoolean();
    CountDownLatch started = new CountDownLatch(1);
    SimulationWorkers workers = new SimulationWorkers(1, PATIENT);
    workers.execute(() -> {
      started.countDown();
      sleep(200);
      finished.set(true);
    });
    assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();

    workers.close();
    AtomicBoolean ranAfterClose = new AtomicBoolean();
    workers.execute(() -> ranAfterClose.set(true));

    assertThat(finished).isTrue();
    assertThat(ranAfterClose).isFalse();
  }

  // See above: closing is what is being tested.
  @SuppressWarnings("PMD.CloseResource")
  @Test
  void closingInterruptsWorkThatOutlastsItsPatience() throws InterruptedException {
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch interrupted = new CountDownLatch(1);
    SimulationWorkers workers = new SimulationWorkers(1, Duration.ofMillis(50));
    workers.execute(() -> {
      started.countDown();
      try {
        Thread.sleep(Duration.ofMinutes(1));
      } catch (InterruptedException e) {
        interrupted.countDown();
      }
    });
    assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();

    workers.close();

    assertThat(interrupted.await(10, TimeUnit.SECONDS)).isTrue();
  }

  // See above: closing is what is being tested.
  @SuppressWarnings("PMD.CloseResource")
  @Test
  void closingFromInterruptedThreadStopsTheWorkAtOnceAndStaysInterrupted()
      throws InterruptedException {
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch interrupted = new CountDownLatch(1);
    SimulationWorkers workers = new SimulationWorkers(1, PATIENT);
    workers.execute(() -> {
      started.countDown();
      try {
        Thread.sleep(Duration.ofMinutes(1));
      } catch (InterruptedException e) {
        interrupted.countDown();
      }
    });
    assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();

    Thread.currentThread().interrupt();
    workers.close();

    // Reading the flag also clears it, so the waiting below is not cut short.
    assertThat(Thread.interrupted()).isTrue();
    assertThat(interrupted.await(10, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  void settingsAreChecked() {
    assertThatIllegalArgumentException().isThrownBy(() -> new SimulationWorkers(0, PATIENT));
    assertThatNullPointerException().isThrownBy(() -> new SimulationWorkers(1, null));
  }

  private static void await(CountDownLatch latch) {
    try {
      assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
