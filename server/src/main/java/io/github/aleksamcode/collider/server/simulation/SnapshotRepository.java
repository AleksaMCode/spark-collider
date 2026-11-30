package io.github.aleksamcode.collider.server.simulation;

import java.util.Optional;
import java.util.UUID;

/** Keeps track of where the beams of simulations were saved. */
public interface SnapshotRepository {

  /** Records a snapshot, replacing a record already kept for that simulation and run. */
  void save(SnapshotRecord snapshot);

  /** The snapshot of a simulation taken after the most runs. */
  Optional<SnapshotRecord> latest(UUID simulationId);

  /** Forgets the snapshots of a simulation taken before it had completed {@code run} runs. */
  void deleteBefore(UUID simulationId, int run);
}
