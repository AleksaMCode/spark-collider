package io.github.aleksamcode.collider.server.simulation;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers which simulations are being removed right now.
 *
 * <p>Removing a simulation takes a call to storage, which can be slow, so it is not made while
 * holding the lock every status change goes through. This takes the lock's place for the one
 * simulation concerned: while it is being removed it can neither be continued nor removed again.
 */
final class Removals {

  private final Set<UUID> inProgress = ConcurrentHashMap.newKeySet();

  /**
   * Marks a simulation as being removed.
   *
   * @return whether it was marked; false if it is being removed already
   */
  boolean begin(UUID id) {
    return inProgress.add(id);
  }

  /** Marks the removal as over, whether it succeeded or not. */
  void end(UUID id) {
    inProgress.remove(id);
  }

  boolean isInProgress(UUID id) {
    return inProgress.contains(id);
  }
}
