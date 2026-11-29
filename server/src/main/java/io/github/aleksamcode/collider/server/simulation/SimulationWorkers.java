package io.github.aleksamcode.collider.server.simulation;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The threads simulations run on. There are as many as simulations may run at the same time; work
 * handed over while all are busy waits, in the order it arrived.
 */
public final class SimulationWorkers implements Executor, AutoCloseable {

  private static final Logger LOG = LoggerFactory.getLogger(SimulationWorkers.class);

  private final ExecutorService threads;
  private final Duration patience;

  /**
   * Starts the workers.
   *
   * @param count number of simulations that may run at the same time, at least 1
   * @param patience how long {@link #close()} waits for running work to end by itself
   */
  public SimulationWorkers(int count, Duration patience) {
    if (count < 1) {
      throw new IllegalArgumentException("count must be >= 1 but was " + count);
    }
    this.patience = Objects.requireNonNull(patience, "patience");
    AtomicInteger number = new AtomicInteger();
    this.threads =
        Executors.newFixedThreadPool(
            count,
            task -> {
              Thread thread = new Thread(task, "simulation-" + number.incrementAndGet());
              // The server decides when to stop; these threads must not keep the JVM alive.
              thread.setDaemon(true);
              return thread;
            });
  }

  /** Hands over work. Work handed over after {@link #close()} is dropped. */
  @Override
  public void execute(Runnable work) {
    try {
      threads.execute(work);
    } catch (RejectedExecutionException e) {
      // Only happens once the server is stopping. What was to be run stays stored as waiting,
      // and is picked up at the next start.
      LOG.debug("Work was handed over after the workers had stopped", e);
    }
  }

  /**
   * Stops the workers: no waiting work is started, and running work is given time to end by itself
   * before it is interrupted.
   */
  @Override
  public void close() {
    threads.shutdown();
    try {
      if (!threads.awaitTermination(patience.toMillis(), TimeUnit.MILLISECONDS)) {
        LOG.warn("Work was still running after {}; interrupting it", patience);
        threads.shutdownNow();
      }
    } catch (InterruptedException e) {
      threads.shutdownNow();
      Thread.currentThread().interrupt();
    }
  }
}
