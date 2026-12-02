package io.github.aleksamcode.collider.bench;

import java.util.Arrays;

/** What a benchmark gives Spark to work with. */
enum Mode {
  /** Spark inside one JVM, on a number of threads. */
  THREADS("threads", "thread"),
  /** A Spark cluster, with a number of workers. */
  WORKERS("workers", "worker");

  private final String label;
  private final String unit;

  Mode(String label, String unit) {
    this.label = label;
    this.unit = unit;
  }

  /** The name of the mode in the settings and in the results. */
  String label() {
    return label;
  }

  /** What one unit of the mode is called: a thread or a worker. */
  String unit() {
    return unit;
  }

  static Mode of(String label) {
    return Arrays.stream(values())
        .filter(mode -> mode.label.equals(label))
        .findFirst()
        .orElseThrow(
            () -> new IllegalArgumentException("mode must be threads or workers but was " + label));
  }
}
