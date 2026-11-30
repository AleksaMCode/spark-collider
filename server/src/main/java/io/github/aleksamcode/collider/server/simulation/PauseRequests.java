package io.github.aleksamcode.collider.server.simulation;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Remembers which running simulations were asked to pause after their current run: single ones that
 * were asked to stop, or all of them because the server is shutting down. It is written by the
 * threads that take requests and read by the threads that run simulations.
 */
final class PauseRequests {

  private final Set<UUID> stops = ConcurrentHashMap.newKeySet();
  private final AtomicBoolean shuttingDown = new AtomicBoolean();

  /** Asks one simulation to stop. */
  void stop(UUID id) {
    stops.add(id);
  }

  /** Asks every simulation to pause, from now on. */
  void shutDown() {
    shuttingDown.set(true);
  }

  boolean isShuttingDown() {
    return shuttingDown.get();
  }

  /** Whether the simulation should not start another run. */
  boolean mustPause(UUID id) {
    return shuttingDown.get() || stops.contains(id);
  }

  /**
   * Forgets that the simulation was asked to stop, once it has been dealt with.
   *
   * @return whether it had been asked to stop
   */
  boolean forgetStop(UUID id) {
    return stops.remove(id);
  }
}
