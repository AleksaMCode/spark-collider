package io.github.aleksamcode.collider.server.simulation;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.config.SimulationSettings;
import io.github.aleksamcode.collider.server.config.StorageSettings;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Checks what listeners are told when a simulation is renamed at the very moment it stores its
 * progress. Each of the two reads the simulation and then tells of it, and what they tell must come
 * in the order in which they read. This needs more than one thread.
 *
 * <p>One of the two is held up right after it read, until the other has either gone all the way or
 * cannot go on because it has to wait for the first.
 */
@Timeout(30)
class SimulationRenameRaceTest {

  private static final int RUNS = 5;
  private static final SimulationSpec SPEC =
      SimulationSpec.from(
          SimulationConfig.builder().beamSize(200).numberOfSeeds(40).runs(RUNS).seed(7).build(), 4);
  private static final Optional<String> BEFORE = Optional.of("Before");
  private static final Optional<String> AFTER = Optional.of("After");

  private final InMemoryStore store = new InMemoryStore();
  private final LocalBeamSessions sessions = new LocalBeamSessions();
  private final Deque<Runnable> handedOver = new ArrayDeque<>();
  private final SimulationEvents events = new SimulationEvents();
  private final SimulationService service =
      new SimulationService(
          store,
          store,
          store,
          sessions,
          // One simulation at a time, a snapshot every 2 runs, 50 particles per sample.
          new SimulationSettings(1, 2, 50),
          new StorageSettings("beams", Optional.empty(), "us-east-1", "key", "secret"),
          Clock.systemUTC(),
          events,
          handedOver::add);

  /** Everything listeners were told of the simulation, in order. */
  private final List<Simulation> told = new CopyOnWriteArrayList<>();

  @BeforeEach
  void listen() {
    events.subscribe(
        new SimulationListener() {
          @Override
          public void onChanged(Simulation simulation) {
            told.add(simulation);
          }

          @Override
          public void onRunCompleted(UUID simulationId, RunSummary summary, RunTiming timing) {
            // Not of interest here.
          }

          @Override
          public void onRemoved(UUID simulationId) {
            // Not of interest here.
          }
        });
  }

  @Test
  void progressReadBeforeRenameIsNotToldAfterIt() throws InterruptedException {
    UUID id = service.create(SPEC, BEFORE).id();
    Thread worker = new Thread(handedOver.remove(), "worker");
    CountDownLatch progressWasRead = new CountDownLatch(1);
    AtomicBoolean renaming = new AtomicBoolean();
    Thread renamer =
        new Thread(
            () -> {
              await(progressWasRead);
              renaming.set(true);
              service.rename(id, AFTER);
            },
            "renamer");
    // The worker reads the name once when it starts, once before its first run and once after
    // every run. After run 3 it is held up between reading the name and telling of it.
    AtomicInteger namesRead = new AtomicInteger();
    store.afterRead(() -> {
      if (Thread.currentThread().equals(worker) && namesRead.incrementAndGet() == 5) {
        progressWasRead.countDown();
        untilDoneOrWaiting(renamer, renaming);
      }
    });

    renamer.start();
    worker.start();
    join(worker);
    join(renamer);

    assertThat(store.find(id).orElseThrow().name()).isEqualTo(AFTER);
    assertToldInOrder();
  }

  @Test
  void renameReadBeforeProgressIsNotToldAfterIt() throws InterruptedException {
    UUID id = service.create(SPEC, BEFORE).id();
    Thread worker = new Thread(handedOver.remove(), "worker");
    // The worker waits before run 3 until the simulation to rename was read.
    CountDownLatch renameWasRead = new CountDownLatch(1);
    CountDownLatch beforeThirdRun = new CountDownLatch(1);
    AtomicBoolean goingOn = new AtomicBoolean();
    sessions.beforeRun(run -> {
      if (run == 3) {
        beforeThirdRun.countDown();
        await(renameWasRead);
        goingOn.set(true);
      }
    });
    Thread renamer = new Thread(() -> service.rename(id, AFTER), "renamer");
    // The rename is held up between reading the simulation and telling of it under its new name.
    store.afterRead(() -> {
      if (Thread.currentThread().equals(renamer)) {
        renameWasRead.countDown();
        untilDoneOrWaiting(worker, goingOn);
      }
    });

    worker.start();
    assertThat(beforeThirdRun.await(10, TimeUnit.SECONDS)).isTrue();
    renamer.start();
    join(renamer);
    join(worker);

    Simulation finished = store.find(id).orElseThrow();
    assertThat(finished.name()).isEqualTo(AFTER);
    assertThat(finished.completedRuns()).isEqualTo(RUNS);
    assertToldInOrder();
  }

  /**
   * Nothing told later is older than what was told before it: the name does not go back to the one
   * the simulation had, and neither does the number of runs it completed.
   */
  private void assertToldInOrder() {
    List<Optional<String>> names = told.stream().map(Simulation::name).toList();
    int renamedAt = names.indexOf(AFTER);
    assertThat(renamedAt).isPositive();
    assertThat(names.subList(renamedAt, names.size())).containsOnly(AFTER);
    assertThat(told.stream().map(Simulation::completedRuns).toList()).isSorted();
    assertThat(told.getLast().status()).isEqualTo(SimulationStatus.FINISHED);
  }

  /**
   * Waits until a thread that has set out on its way has either come to its end or cannot go on: it
   * waits for a lock that the calling thread holds.
   */
  private static void untilDoneOrWaiting(Thread other, AtomicBoolean setOut) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (System.nanoTime() < deadline
        && !(setOut.get()
            && (other.getState() == Thread.State.WAITING
                || other.getState() == Thread.State.TERMINATED))) {
      Thread.onSpinWait();
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void join(Thread thread) throws InterruptedException {
    thread.join(10_000);
    assertThat(thread.isAlive()).isFalse();
  }
}
