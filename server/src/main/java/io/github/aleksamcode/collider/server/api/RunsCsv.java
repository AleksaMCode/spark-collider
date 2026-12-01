package io.github.aleksamcode.collider.server.api;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.UUID;

/**
 * The figures of the runs of a simulation as a CSV file: a line of column names, then a line for
 * every run.
 *
 * <p>The file is written to be read by a program. Numbers are written in full with a point,
 * whatever the language of the server or the reader is, and times as they are in the API. Lines end
 * as RFC 4180 has it. No value in it can contain a comma, a quote or a line break, so none is
 * quoted.
 */
final class RunsCsv {

  /** The media type of the file. */
  static final String MEDIA_TYPE = "text/csv; charset=utf-8";

  private static final String LINE_END = "\r\n";
  private static final String SEPARATOR = ",";

  /** The columns every file has, before one for every bin of the charge histogram. */
  private static final List<String> COLUMNS =
      List.of(
          "run",
          "mean_charge",
          "mean_energy",
          "max_energy",
          "total_energy",
          "particle_count",
          "decay_mode",
          "duration_ms",
          "completed_at");

  /** How many characters of the name of a simulation go into the name of its file. */
  private static final int LONGEST_NAME_IN_FILE_NAME = 60;

  private RunsCsv() {}

  /**
   * Writes the runs as CSV.
   *
   * @param runs the runs, in the order they are to be written
   * @return the whole file; only the line of column names if there are no runs
   */
  static String of(List<RunOverview> runs) {
    // Every run of a simulation has the same bins. Should that ever not hold, no count is lost:
    // there are as many columns as the run with the most bins needs.
    int bins = runs.stream().mapToInt(run -> run.chargeHistogram().size()).max().orElse(0);
    StringBuilder csv = new StringBuilder();
    StringJoiner names = new StringJoiner(SEPARATOR);
    COLUMNS.forEach(names::add);
    for (int bin = 1; bin <= bins; bin++) {
      names.add("charge_bin_" + bin);
    }
    csv.append(names).append(LINE_END);
    for (RunOverview run : runs) {
      csv.append(line(run, bins)).append(LINE_END);
    }
    return csv.toString();
  }

  private static String line(RunOverview run, int bins) {
    StringJoiner values = new StringJoiner(SEPARATOR);
    values
        .add(Integer.toString(run.run()))
        .add(Double.toString(run.meanCharge()))
        .add(Double.toString(run.meanEnergy()))
        .add(Double.toString(run.maxEnergy()))
        .add(Double.toString(run.totalEnergy()))
        .add(Long.toString(run.particleCount()))
        .add(run.decayMode().name())
        // Empty for a run that was stored before this was measured.
        .add(Optional.ofNullable(run.durationMillis()).map(Object::toString).orElse(""))
        .add(Optional.ofNullable(run.completedAt()).map(Object::toString).orElse(""));
    List<Long> counts = run.chargeHistogram();
    for (int bin = 0; bin < bins; bin++) {
      values.add(bin < counts.size() ? Long.toString(counts.get(bin)) : "");
    }
    return values.toString();
  }

  /**
   * What to call the file of a simulation: its name, if it has one, and the start of its id, which
   * tells it from another simulation of the same name.
   *
   * <p>Only letters and digits of the name that every file system and every browser takes are kept,
   * in small letters, with a hyphen for whatever is between them.
   */
  static String fileName(UUID id, Optional<String> name) {
    String kept =
        name.orElse("")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-|-$", "");
    if (kept.length() > LONGEST_NAME_IN_FILE_NAME) {
      kept = kept.substring(0, LONGEST_NAME_IN_FILE_NAME).replaceAll("-$", "");
    }
    String start = id.toString().substring(0, 8);
    return (kept.isEmpty() ? "simulation" : kept) + "-" + start + "-runs.csv";
  }
}
