package io.github.aleksamcode.collider.server.simulation;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Where the beam of a simulation was saved.
 *
 * @param simulationId the simulation the beam belongs to
 * @param run number of runs the simulation had completed when the beam was saved
 * @param location the URI the snapshot was saved to
 * @param particleCount number of particles in the saved beam
 * @param createdAt when the snapshot was taken
 */
public record SnapshotRecord(
    UUID simulationId, int run, String location, long particleCount, Instant createdAt) {

  /** Validates the record. The time is cut to the microsecond, as the database keeps it. */
  public SnapshotRecord {
    Objects.requireNonNull(simulationId, "simulationId");
    Objects.requireNonNull(location, "location");
    createdAt = Objects.requireNonNull(createdAt, "createdAt").truncatedTo(ChronoUnit.MICROS);
    if (run < 0) {
      throw new IllegalArgumentException("run must be >= 0 but was " + run);
    }
  }
}
