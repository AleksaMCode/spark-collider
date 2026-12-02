package io.github.aleksamcode.collider.bench;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Runs small benchmarks on Spark inside the test JVM. */
class BenchmarkMainTest {

  private static final String THREADS = "mode=threads";
  private static final String TWO = "units=2";
  private static final String NO_WARM_UP = "warmUpRuns=0";
  private static final String ONE_RUN = "timedRuns=1";

  private static List<String> output(String... arguments) {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
      BenchmarkMain.run(Arguments.parse(arguments), out);
    }
    return bytes.toString(StandardCharsets.UTF_8).lines().toList();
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
    // No cluster here: Spark inside this JVM stands in for it, which changes nothing about how
    // the cores are counted.
    List<String> lines =
        output(
            "mode=workers",
            TWO,
            "master=local[2]",
            "coresPerWorker=3",
            "beamSizes=2000",
            NO_WARM_UP,
            ONE_RUN);

    Measurement measured = Measurement.parse(lines.get(1));
    assertThat(measured.mode()).isEqualTo(Mode.WORKERS);
    assertThat(measured.units()).isEqualTo(2);
    assertThat(measured.cores()).isEqualTo(6);
    assertThat(measured.partitions()).isEqualTo(12);
  }

  @Test
  void workersNeedToBeToldWhereTheClusterIs() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> output("mode=workers", TWO, "beamSizes=2000"))
        .withMessageContaining("master");
  }

  @Test
  void refusesModeItDoesNotKnow() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> output("mode=gpus", TWO, "beamSizes=2000"))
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
