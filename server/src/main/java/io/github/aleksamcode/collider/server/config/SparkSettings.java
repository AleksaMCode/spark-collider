package io.github.aleksamcode.collider.server.config;

import java.util.Objects;

/**
 * Where simulations run.
 *
 * @param master the Spark master URL: {@code local[*]} runs Spark inside the server using every
 *     core, and {@code spark://host:7077} sends the work to a cluster
 */
public record SparkSettings(String master) {

  /** Validates the settings. */
  public SparkSettings {
    Objects.requireNonNull(master, "master");
  }

  /** Spark inside the server, using every core of the machine. */
  public static SparkSettings defaults() {
    return new SparkSettings("local[*]");
  }
}
