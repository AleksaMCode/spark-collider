package io.github.aleksamcode.collider.bench;

import io.github.aleksamcode.collider.bench.Summary.Setup;
import io.github.aleksamcode.collider.bench.Summary.Timing;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

/** Writes what was measured as tables in Markdown: a row for every size of beam. */
final class SummaryTables {

  private static final String NOT_MEASURED = "–";
  private static final double WHOLE_FROM = 100;

  private SummaryTables() {}

  static String write(Summary summary) {
    String baseline = summary.baseline().map(Setup::label).orElse(NOT_MEASURED);
    return "## Time of one run\n\n"
        + "The median of the timed runs in milliseconds, with the fastest and the slowest of"
        + " them in brackets.\n\n"
        + table(
            summary,
            (setup, beamSize) ->
                summary.timing(setup, beamSize).map(SummaryTables::time).orElse(NOT_MEASURED))
        + "\n## Speed-up\n\n"
        + "How many times faster a run is than on "
        + baseline
        + " with the same beam, by the medians. Below 1 it is slower.\n\n"
        + table(
            summary,
            (setup, beamSize) ->
                summary.speedUp(setup, beamSize).map(Summary::times).orElse(NOT_MEASURED));
  }

  private static String table(Summary summary, BiFunction<Setup, Integer, String> cell) {
    List<Setup> setups = summary.setups();
    StringBuilder table = new StringBuilder(row("Particles", setups.stream().map(Setup::label)));
    table.append(row("---:", setups.stream().map(setup -> "---:")));
    for (int beamSize : summary.beamSizes()) {
      table.append(
          row(
              Summary.grouped(beamSize),
              setups.stream().map(setup -> cell.apply(setup, beamSize))));
    }
    return table.toString();
  }

  private static String row(String first, java.util.stream.Stream<String> rest) {
    return rest.collect(Collectors.joining(" | ", "| " + first + " | ", " |\n"));
  }

  private static String time(Timing timing) {
    return millis(timing.median())
        + " ("
        + millis(timing.lowest())
        + "–"
        + millis(timing.highest())
        + ")";
  }

  /** Whole milliseconds from a hundred up, where a tenth says nothing; one decimal below. */
  private static String millis(double millis) {
    return String.format(Locale.ROOT, millis >= WHOLE_FROM ? "%,.0f" : "%.1f", millis);
  }
}
