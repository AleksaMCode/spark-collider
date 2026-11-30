package io.github.aleksamcode.collider.server.simulation;

import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.engine.SummaryOptions;
import java.util.Optional;

/**
 * Where beams live while simulations run, and where their snapshots are kept. It is the server's
 * only view of the system that does the computing, so the rest of the server does not depend on
 * which one that is.
 */
public interface BeamSessions {

  /**
   * Prepares the beam of a simulation.
   *
   * @param config the settings of the simulation
   * @param options how much detail the run summaries carry
   * @param partitions number of partitions the beam is split into
   * @param snapshot the location of a snapshot to continue from; empty to start a new beam
   * @throws IllegalArgumentException if there is no complete snapshot at the location
   */
  BeamSession open(
      SimulationConfig config, SummaryOptions options, int partitions, Optional<String> snapshot);

  /** Removes the snapshot at a location. Nothing happens if there is none. */
  void deleteSnapshot(String location);
}
