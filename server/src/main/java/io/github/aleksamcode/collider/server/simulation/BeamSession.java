package io.github.aleksamcode.collider.server.simulation;

import io.github.aleksamcode.collider.engine.RunSummary;

/** The beam of one simulation while it is being run. Closing it frees what the beam occupies. */
public interface BeamSession extends AutoCloseable {

  /** Number of runs the beam has been through. */
  int completedRuns();

  /** Current number of particles in the beam. */
  long beamSize();

  /** Executes the next run and returns what it reported. */
  RunSummary runOnce();

  /**
   * Saves the beam as it is now, replacing a snapshot already at the location. Until the new
   * snapshot is complete, the one that was there stays in place.
   */
  void save(String location);

  @Override
  void close();
}
