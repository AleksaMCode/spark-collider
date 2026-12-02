package io.github.aleksamcode.collider.bench;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Turns the measurements of a benchmark into what is read: beside the {@code results.csv} of a
 * folder it writes {@code summary.md}, the tables, and {@code chart.svg}, the picture. Nothing is
 * measured here, so it can be run again on old results whenever the tables or the picture change.
 *
 * <p>Started with the folder, as {@code folder=bench/results/2026-12-02}.
 */
public final class ReportMain {

  private ReportMain() {}

  /** Writes the tables and the picture. */
  public static void main(String[] args) throws IOException {
    write(Path.of(Arguments.parse(args).text("folder")));
  }

  static void write(Path folder) throws IOException {
    Summary summary = Summary.read(folder.resolve("results.csv"));
    Files.writeString(
        folder.resolve("summary.md"), SummaryTables.write(summary), StandardCharsets.UTF_8);
    Optional<String> chart = SpeedUpChart.draw(summary);
    if (chart.isPresent()) {
      Files.writeString(folder.resolve("chart.svg"), chart.get(), StandardCharsets.UTF_8);
    } else {
      // A picture left from earlier results would be shown as that of these.
      Files.deleteIfExists(folder.resolve("chart.svg"));
    }
  }
}
