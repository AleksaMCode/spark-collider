package io.github.aleksamcode.collider.bench;

import java.io.PrintStream;
import java.time.Duration;
import java.util.function.ToIntFunction;
import org.apache.spark.SparkConf;
import org.apache.spark.api.java.JavaSparkContext;

/**
 * Times simulations on Spark, and writes the time of every run as a line of CSV to the standard
 * output. What is logged goes to the standard error, so the output is the file of results.
 *
 * <p>Started with settings of the form {@code name=value}:
 *
 * <ul>
 *   <li>{@code mode}: {@code threads} for Spark inside this JVM, {@code workers} for a cluster
 *   <li>{@code units}: the numbers of threads to go through, as in {@code 1,2,4,8}, or the number
 *       of workers the cluster has
 *   <li>{@code beamSizes}: the sizes of beam to go through
 *   <li>{@code master}: where the cluster is, for {@code workers}
 *   <li>{@code coresPerWorker}: the cores each worker offers, for {@code workers}; 2 if left out
 *   <li>{@code warmUpRuns} and {@code timedRuns}: 2 and 5 if left out
 *   <li>{@code executorWaitSeconds}: how long the executors of a cluster are waited for before a
 *       case, for {@code workers}; 30 if left out
 * </ul>
 *
 * <p>Settings of Spark are given to the JVM, as {@code -Dspark.executor.memory=4g}.
 */
public final class BenchmarkMain {

  private static final String APPLICATION_NAME = "spark-collider-bench";

  private BenchmarkMain() {}

  /** Runs the benchmark the settings ask for. */
  public static void main(String[] args) {
    run(Arguments.parse(args), System.out);
  }

  static void run(Arguments arguments, PrintStream out) {
    run(arguments, out, ExecutorCores::registered);
  }

  /**
   * Runs the benchmark the settings ask for.
   *
   * @param executorCores how to count the cores of the executors that are with the driver
   */
  static void run(
      Arguments arguments, PrintStream out, ToIntFunction<JavaSparkContext> executorCores) {
    Mode mode = Mode.of(arguments.text("mode"));
    Benchmark benchmark =
        new Benchmark(arguments.number("warmUpRuns", 2), arguments.number("timedRuns", 5));
    Duration patience = Duration.ofSeconds(arguments.number("executorWaitSeconds", 30));
    out.println(Measurement.HEADER);
    for (int units : arguments.numbers("units")) {
      int cores = mode == Mode.THREADS ? units : units * arguments.number("coresPerWorker", 2);
      SparkConf conf = configuration(mode, arguments, units, cores);
      try (JavaSparkContext spark = new JavaSparkContext(conf)) {
        for (int beamSize : arguments.numbers("beamSizes")) {
          if (mode == Mode.WORKERS) {
            // Before every case, so one is not measured on what an earlier one lost either.
            ExecutorCores.await(() -> executorCores.applyAsInt(spark), cores, patience);
          }
          benchmark.measure(
              spark,
              mode,
              units,
              cores,
              beamSize,
              measurement -> {
                out.println(measurement.toCsv());
                out.flush();
              });
        }
      }
    }
  }

  private static SparkConf configuration(Mode mode, Arguments arguments, int units, int cores) {
    SparkConf conf =
        new SparkConf().setAppName(APPLICATION_NAME).setIfMissing("spark.ui.enabled", "false");
    if (mode == Mode.THREADS) {
      return conf.setMaster("local[" + units + "]");
    }
    return conf.setMaster(arguments.text("master"))
        // Every core of the cluster, and no run before the executors on all of them are there.
        .set("spark.cores.max", String.valueOf(cores))
        .set("spark.scheduler.minRegisteredResourcesRatio", "1.0");
  }
}
