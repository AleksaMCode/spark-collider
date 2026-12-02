package io.github.aleksamcode.collider.server.api;

import io.github.aleksamcode.collider.server.simulation.SnapshotRecord;
import java.time.Instant;

/**
 * When the beam of a simulation was last saved, which is where the simulation continues from: the
 * runs after it are done again.
 *
 * <p>Where the beam was saved is not part of this. That is an address in the storage of the server,
 * which nobody who asks through the API can do anything with.
 *
 * @param run the run after which the beam was saved; 0 for a beam saved before its first run
 * @param particleCount the number of particles that were saved
 * @param savedAt when the beam was saved
 */
public record SnapshotView(int run, long particleCount, Instant savedAt) {

  /** What is shown of a snapshot. */
  public static SnapshotView of(SnapshotRecord snapshot) {
    return new SnapshotView(snapshot.run(), snapshot.particleCount(), snapshot.createdAt());
  }
}
