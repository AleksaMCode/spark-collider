package io.github.aleksamcode.collider.bench;

import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.engine.SummaryOptions;
import io.github.aleksamcode.collider.spark.SparkBeamRunner;
import io.github.aleksamcode.collider.spark.SparkRunnerOptions;
import java.util.function.Consumer;
import org.apache.spark.api.java.JavaSparkContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Times the runs of a simulation on the Spark it is given.
 *
 * <p>A simulation is started for every case, with the same settings but for the size of the beam,
 * so the cases differ only in what is measured. Its first runs are not timed: in them the beam is
 * created, and the JVMs compile the code they will be running. Nothing is saved while it runs.
 */
final class Benchmark {

  /** One particle in this many seeds the next beam. */
  static final int PARTICLES_PER_SEED = 10;

  /** Bunch crossings in every run. */
  static final int CROSSINGS_PER_RUN = 20;

  /** Partitions for every core, so that a core that is done early has more to take up. */
  static final int PARTITIONS_PER_CORE = 2;

  private static final long SEED = 2026;
  private static final double NANOS_PER_MILLI = 1e6;
  private static final Logger LOG = LoggerFactory.getLogger(Benchmark.class);

  private final int warmUpRuns;
  private final int timedRuns;

  Benchmark(int warmUpRuns, int timedRuns) {
    if (warmUpRuns < 0 || timedRuns < 1) {
      throw new IllegalArgumentException(
          "Needs no fewer than 0 warm-up runs and 1 timed run, but was given "
              + warmUpRuns
              + " and "
              + timedRuns);
    }
    this.warmUpRuns = warmUpRuns;
    this.timedRuns = timedRuns;
  }

  /** Runs one simulation and hands over the time of each of its timed runs as it is known. */
  void measure(
      JavaSparkContext spark,
      Mode mode,
      int units,
      int cores,
      int beamSize,
      Consumer<Measurement> measured) {
    SimulationConfig config =
        SimulationConfig.builder()
            .beamSize(beamSize)
            .numberOfSeeds(Math.max(1, beamSize / PARTICLES_PER_SEED))
            .crossingsPerRun(CROSSINGS_PER_RUN)
            .runs(warmUpRuns + timedRuns)
            .seed(SEED)
            .build();
    SparkRunnerOptions options = new SparkRunnerOptions(cores * PARTITIONS_PER_CORE);
    int partitions = options.partitionsFor(beamSize);
    LOG.info("{} {}, {} particles: started", units, mode.label(), beamSize);
    try (SparkBeamRunner runner =
        new SparkBeamRunner(spark, config, SummaryOptions.defaults(), options)) {
      runner.run(warmUpRuns);
      for (int run = 1; run <= timedRuns; run++) {
        long start = System.nanoTime();
        runner.runOnce();
        double millis = (System.nanoTime() - start) / NANOS_PER_MILLI;
        measured.accept(new Measurement(mode, units, cores, partitions, beamSize, run, millis));
        LOG.info(
            "{} {}, {} particles: run {} took {} ms", units, mode.label(), beamSize, run, millis);
      }
    }
  }
}
