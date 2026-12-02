package io.github.aleksamcode.collider.bench;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.ToIntFunction;
import org.apache.spark.api.java.JavaSparkContext;
import org.junit.jupiter.api.Test;

/** Runs small benchmarks on Spark inside the test JVM. */
class BenchmarkMainTest {

  private static final String THREADS = "mode=threads";
  private static final String TWO = "units=2";
  private static final String NO_WARM_UP = "warmUpRuns=0";
  private static final String ONE_RUN = "timedRuns=1";

  private static final String WORKERS = "mode=workers";
  private static final String LOCAL = "master=local[2]";
  private static final String BEAM = "beamSizes=2000";

  private static List<String> output(String... arguments) {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
      BenchmarkMain.run(Arguments.parse(arguments), out);
    }
    return bytes.toString(StandardCharsets.UTF_8).lines().toList();
  }

  /** What a benchmark on workers writes when the cluster has the cores given. */
  private static ByteArrayOutputStream onCluster(int cores, String... arguments) {
    ToIntFunction<JavaSparkContext> executorCores = spark -> cores;
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
      BenchmarkMain.run(Arguments.parse(arguments), out, executorCores);
    }
    return bytes;
  }

  @Test
  void writesLineForEveryTimedRunOfEveryCase() {
    List<String> lines =
        output(THREADS, "units=1,2", "beamSizes=400,1000", "warmUpRuns=1", "timedRuns=2");

    assertThat(lines).first().isEqualTo(Measurement.HEADER);
    List<Measurement> measurements = lines.stream().skip(1).map(Measurement::parse).toList();
    assertThat(measurements)
        .extracting(Measurement::mode, Measurement::units, Measurement::beamSize, Measurement::run)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(Mode.THREADS, 1, 400, 1),
            org.assertj.core.groups.Tuple.tuple(Mode.THREADS, 1, 400, 2),
            org.assertj.core.groups.Tuple.tuple(Mode.THREADS, 1, 1000, 1),
            org.assertj.core.groups.Tuple.tuple(Mode.THREADS, 1, 1000, 2),
            org.assertj.core.groups.Tuple.tuple(Mode.THREADS, 2, 400, 1),
            org.assertj.core.groups.Tuple.tuple(Mode.THREADS, 2, 400, 2),
            org.assertj.core.groups.Tuple.tuple(Mode.THREADS, 2, 1000, 1),
            org.assertj.core.groups.Tuple.tuple(Mode.THREADS, 2, 1000, 2));
    assertThat(measurements).allSatisfy(measured -> assertThat(measured.millis()).isPositive());
  }

  @Test
  void threadIsOneCoreAndCoreHasTwoPartitions() {
    List<Measurement> measurements =
        output(THREADS, TWO, "beamSizes=1000", NO_WARM_UP, ONE_RUN).stream()
            .skip(1)
            .map(Measurement::parse)
            .toList();

    assertThat(measurements)
        .singleElement()
        .satisfies(measured -> {
          assertThat(measured.cores()).isEqualTo(2);
          assertThat(measured.partitions()).isEqualTo(4);
        });
  }

  @Test
  void beamTooSmallForThePartitionsIsRecordedWithThoseItGot() {
    List<String> lines = output(THREADS, TWO, "beamSizes=200", NO_WARM_UP, ONE_RUN);

    assertThat(Measurement.parse(lines.get(1)).partitions()).isEqualTo(2);
  }

  @Test
  void workersCountTheirCores() {
    // No cluster here: Spark inside this JVM stands in for it, and is said to have the cores of
    // one, which changes nothing about how the cores are counted.
    List<String> lines =
        onCluster(6, WORKERS, TWO, LOCAL, "coresPerWorker=3", BEAM, NO_WARM_UP, ONE_RUN)
            .toString(StandardCharsets.UTF_8)
            .lines()
            .toList();

    Measurement measured = Measurement.parse(lines.get(1));
    assertThat(measured.mode()).isEqualTo(Mode.WORKERS);
    assertThat(measured.units()).isEqualTo(2);
    assertThat(measured.cores()).isEqualTo(6);
    assertThat(measured.partitions()).isEqualTo(12);
  }

  @Test
  void measuresNothingOnFewerCoresThanAskedFor() {
    ByteArrayOutputStream written = new ByteArrayOutputStream();
    ToIntFunction<JavaSparkContext> oneWorkerOnly = spark -> 3;

    assertThatIllegalStateException()
        .isThrownBy(() -> {
          try (PrintStream out = new PrintStream(written, true, StandardCharsets.UTF_8)) {
            BenchmarkMain.run(
                Arguments.parse(
                    WORKERS,
                    TWO,
                    LOCAL,
                    "coresPerWorker=3",
                    BEAM,
                    "executorWaitSeconds=0",
                    NO_WARM_UP,
                    ONE_RUN),
                out,
                oneWorkerOnly);
          }
        })
        .withMessageContaining("6 cores")
        .withMessageContaining("3 were there");
    assertThat(written.toString(StandardCharsets.UTF_8).lines())
        .containsExactly(Measurement.HEADER);
  }

  @Test
  void sparkInsideOneJvmHasNoExecutorsButTheDriver() {
    // The real count, where there is no cluster: so a benchmark on workers refuses to run here.
    assertThatIllegalStateException()
        .isThrownBy(() -> output(WORKERS, TWO, LOCAL, BEAM, "executorWaitSeconds=0", NO_WARM_UP))
        .withMessageContaining("0 were there");
  }

  @Test
  void workersNeedToBeToldWhereTheClusterIs() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> output(WORKERS, TWO, BEAM))
        .withMessageContaining("master");
  }

  @Test
  void refusesModeItDoesNotKnow() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> output("mode=gpus", TWO, BEAM))
        .withMessageContaining("gpus");
  }

  @Test
  void refusesToTimeNoRunsAtAll() {
    assertThatIllegalArgumentException().isThrownBy(() -> new Benchmark(1, 0));
    assertThatIllegalArgumentException().isThrownBy(() -> new Benchmark(-1, 1));
  }

  @Test
  void runsFromTheCommandLine() {
    assertThatCode(() ->
            BenchmarkMain.main(
                new String[] {THREADS, "units=1", "beamSizes=400", NO_WARM_UP, ONE_RUN}))
        .doesNotThrowAnyException();
  }
}
