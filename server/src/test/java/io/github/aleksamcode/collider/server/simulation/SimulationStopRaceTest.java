package io.github.aleksamcode.collider.server.simulation;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.config.SimulationSettings;
import io.github.aleksamcode.collider.server.config.StorageSettings;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Checks what happens when two workers deal with the same simulation one right after the other: the
 * first is still closing its beam session when the second has already continued the simulation.
 * This needs more than one thread, which the other tests of the service do without.
 */
@Timeout(30)
class SimulationStopRaceTest {

  private static final SimulationSpec SPEC =
      SimulationSpec.from(
          SimulationConfig.builder().beamSize(200).numberOfSeeds(40).runs(5).seed(7).build(), 4);

  private final InMemoryStore store = new InMemoryStore();
  private final LocalBeamSessions sessions = new LocalBeamSessions();
  private final Deque<Runnable> handedOver = new ArrayDeque<>();
  private final SimulationService service =
      new SimulationService(
          store,
          store,
          store,
          sessions,
          // Two simulations at a time, a snapshot every 2 runs, 50 particles per sample.
          new SimulationSettings(2, 2, 50),
          new StorageSettings("beams", Optional.empty(), "us-east-1", "key", "secret"),
          Clock.systemUTC(),
          new SimulationEvents(),
          handedOver::add);

  @Test
  void stopAskedOfContinuedSimulationSurvivesTheEndOfItsEarlierAttempt()
      throws InterruptedException {
    UUID id = service.create(SPEC).id();
    sessions.beforeRun(run -> {
      if (run == 2) {
        service.stop(id);
      }
    });
    CountDownLatch earlierIsClosing = new CountDownLatch(1);
    CountDownLatch earlierMayEnd = new CountDownLatch(1);
    sessions.whileClosing(() -> {
      earlierIsClosing.countDown();
      await(earlierMayEnd);
    });
    // The earlier attempt runs on a worker of its own. It stops after run 2, stores that, and
    // is then held up while it closes its beam session.
    Thread earlier = new Thread(handedOver.remove(), "earlier-attempt");
    earlier.start();
    assertThat(earlierIsClosing.await(10, TimeUnit.SECONDS)).isTrue();
    assertThat(store.find(id).orElseThrow().status()).isEqualTo(SimulationStatus.STOPPED);

    // Meanwhile the simulation is continued by another worker, and asked to stop before run 4.
    sessions.whileClosing(() -> {});
    sessions.beforeRun(run -> {
      if (run == 4) {
        service.stop(id);
        // Only now does the earlier attempt come to its end.
        earlierMayEnd.countDown();
        join(earlier);
      }
    });
    service.resume(id, OptionalInt.empty());
    handedOver.remove().run();

    // The request was meant for the later attempt, and the earlier one must not take it away.
    Simulation stopped = store.find(id).orElseThrow();
    assertThat(stopped.status()).isEqualTo(SimulationStatus.STOPPED);
    assertThat(stopped.completedRuns()).isEqualTo(4);
  }

  private static void await(CountDownLatch latch) {
    try {
      assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void join(Thread thread) {
    try {
      thread.join(10_000);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    assertThat(thread.isAlive()).isFalse();
  }
}
