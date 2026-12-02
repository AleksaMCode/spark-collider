package io.github.aleksamcode.collider.bench;

import java.time.Duration;
import java.util.function.IntSupplier;
import org.apache.spark.api.java.JavaSparkContext;
import org.apache.spark.status.api.v1.ExecutorSummary;
import scala.jdk.javaapi.CollectionConverters;

/**
 * The cores a cluster has really given: those of the executors that are with the driver.
 *
 * <p>Spark does not wait for them for ever. Told to start no run before every executor is there, it
 * still starts after half a minute with the ones it has, and a case would then be timed on fewer
 * cores than its measurements say.
 */
final class ExecutorCores {

  /** The name Spark lists the driver under, among the executors. */
  private static final String DRIVER = "driver";

  private static final Duration PAUSE = Duration.ofMillis(200);
  private static final double NANOS_PER_SECOND = 1e9;

  private ExecutorCores() {}

  /** The cores of the executors that are with the driver now, the driver's own not among them. */
  static int registered(JavaSparkContext spark) {
    return CollectionConverters.asJava(spark.sc().statusStore().executorList(true)).stream()
        .filter(executor -> !DRIVER.equals(executor.id()))
        .mapToInt(ExecutorSummary::totalCores)
        .sum();
  }

  /**
   * Returns once exactly the cores asked for are there, and fails if they are not within the time
   * given.
   *
   * @throws IllegalStateException if they are not, so that nothing is measured on other cores than
   *     the measurements would say
   */
  static void await(IntSupplier registered, int wanted, Duration patience) {
    long deadline = System.nanoTime() + patience.toNanos();
    int cores = registered.getAsInt();
    while (cores != wanted && System.nanoTime() < deadline) {
      pause();
      cores = registered.getAsInt();
    }
    if (cores != wanted) {
      throw new IllegalStateException(
          "Asked for "
              + wanted
              + " cores on executors, but "
              + cores
              + " were there after "
              + patience.toNanos() / NANOS_PER_SECOND
              + " seconds. Nothing is measured on them.");
    }
  }

  private static void pause() {
    try {
      Thread.sleep(PAUSE);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while waiting for the executors", e);
    }
  }
}
