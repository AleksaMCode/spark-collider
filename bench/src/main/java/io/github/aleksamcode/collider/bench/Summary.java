package io.github.aleksamcode.collider.bench;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What a file of measurements comes to: for every case and size of beam, the time a run usually
 * took, and how that compares with the case everything is compared with.
 */
final class Summary {

  private static final Comparator<Setup> IN_ORDER =
      Comparator.comparing(Setup::mode).thenComparingInt(Setup::units);

  /** The times of the runs, by what they ran on and then by the size of the beam. */
  private final Map<Setup, Map<Integer, Timing>> timings;

  private Summary(Map<Setup, Map<Integer, Timing>> timings) {
    this.timings = timings;
  }

  /**
   * What Spark had to work with in a case.
   *
   * @param mode threads of one JVM, or workers of a cluster
   * @param units how many of them
   * @param cores how many cores that comes to
   */
  record Setup(Mode mode, int units, int cores) {

    /** As a heading: "1 thread", "4 threads", "2 workers (4 cores)". */
    String label() {
      String counted = units + " " + (units == 1 ? mode.unit() : mode.label());
      return mode == Mode.THREADS ? counted : counted + " (" + cores + " cores)";
    }
  }

  /**
   * How long the timed runs of one case took, in milliseconds.
   *
   * @param median the time in the middle: half of the runs were faster, half slower
   * @param lowest the fastest run
   * @param highest the slowest run
   */
  record Timing(double median, double lowest, double highest) {

    static Timing of(List<Double> millis) {
      List<Double> sorted = millis.stream().sorted().toList();
      int middle = sorted.size() / 2;
      double median =
          sorted.size() % 2 == 1
              ? sorted.get(middle)
              : (sorted.get(middle - 1) + sorted.get(middle)) / 2;
      return new Timing(median, sorted.getFirst(), sorted.getLast());
    }
  }

  /** Reads a file of measurements: a line of headings, then a line for every timed run. */
  static Summary read(Path file) throws IOException {
    try (Stream<String> lines = Files.lines(file, StandardCharsets.UTF_8)) {
      return of(lines.skip(1).filter(line -> !line.isBlank()).map(Measurement::parse).toList());
    }
  }

  static Summary of(List<Measurement> measurements) {
    Map<Setup, Map<Integer, Timing>> timings = new TreeMap<>(IN_ORDER);
    measurements.stream()
        .collect(
            Collectors.groupingBy(
                measurement ->
                    new Setup(measurement.mode(), measurement.units(), measurement.cores()),
                Collectors.groupingBy(
                    Measurement::beamSize,
                    TreeMap::new,
                    Collectors.mapping(
                        Measurement::millis,
                        Collectors.collectingAndThen(Collectors.toList(), Timing::of)))))
        .forEach(timings::put);
    return new Summary(timings);
  }

  /** What the cases ran on: the threads first, then the workers, each from few to many. */
  List<Setup> setups() {
    return List.copyOf(timings.keySet());
  }

  /** The sizes of beam that were measured, from small to large. */
  List<Integer> beamSizes() {
    return timings.values().stream()
        .flatMap(byBeam -> byBeam.keySet().stream())
        .distinct()
        .sorted()
        .toList();
  }

  /** The time of a case, or nothing if it was not measured. */
  Optional<Timing> timing(Setup setup, int beamSize) {
    return Optional.ofNullable(timings.getOrDefault(setup, Map.of()).get(beamSize));
  }

  /**
   * What every case is compared with: the fewest threads that were measured, which is one thread
   * unless the benchmark was asked for something else. Nothing if nothing was measured.
   */
  Optional<Setup> baseline() {
    return setups().stream().findFirst();
  }

  /**
   * How many times faster a run was than on the baseline, for the same size of beam, by the
   * medians. Nothing if either of the two was not measured.
   */
  Optional<Double> speedUp(Setup setup, int beamSize) {
    return baseline()
        .flatMap(base -> timing(base, beamSize))
        .flatMap(base -> timing(setup, beamSize).map(own -> base.median() / own.median()));
  }

  /** A whole number with commas between the thousands, as in 10,000,000. */
  static String grouped(int number) {
    return String.format(Locale.ROOT, "%,d", number);
  }

  /** A speed-up as it is written: 5.2× and 0.31×. */
  static String times(double speedUp) {
    return String.format(Locale.ROOT, speedUp < 1 ? "%.2f×" : "%.1f×", speedUp);
  }
}
