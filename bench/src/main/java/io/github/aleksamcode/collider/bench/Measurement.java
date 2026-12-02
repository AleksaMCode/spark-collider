package io.github.aleksamcode.collider.bench;

import java.util.Locale;

/**
 * How long one run of a simulation took.
 *
 * @param mode what Spark had to work with
 * @param units how many threads or workers
 * @param cores how many cores that comes to
 * @param partitions how many partitions the beam was split into
 * @param beamSize particles in the beam
 * @param run which of the timed runs this is, from 1; the runs before them are not kept
 * @param millis how long the run took, in milliseconds
 */
record Measurement(
    Mode mode, int units, int cores, int partitions, int beamSize, int run, double millis) {

  /** The first line of a file of measurements. */
  static final String HEADER = "mode,units,cores,partitions,beam_size,run,duration_ms";

  private static final int COLUMNS = 7;

  /** The measurement as a line of a file of measurements. */
  String toCsv() {
    return String.format(
        Locale.ROOT,
        "%s,%d,%d,%d,%d,%d,%.3f",
        mode.label(),
        units,
        cores,
        partitions,
        beamSize,
        run,
        millis);
  }

  static Measurement parse(String line) {
    String[] cells = line.split(",", -1);
    if (cells.length != COLUMNS) {
      throw new IllegalArgumentException("Not a line of measurements: " + line);
    }
    return new Measurement(
        Mode.of(cells[0]),
        Integer.parseInt(cells[1]),
        Integer.parseInt(cells[2]),
        Integer.parseInt(cells[3]),
        Integer.parseInt(cells[4]),
        Integer.parseInt(cells[5]),
        Double.parseDouble(cells[6]));
  }
}
