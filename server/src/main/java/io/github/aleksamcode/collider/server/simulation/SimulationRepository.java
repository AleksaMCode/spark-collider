package io.github.aleksamcode.collider.server.simulation;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Keeps the simulations the server knows about. */
public interface SimulationRepository {

  /** Stores a new simulation. */
  void insert(Simulation simulation);

  /**
   * Stores the current state of a simulation that is already kept: its status, progress, target and
   * error.
   *
   * @return whether the simulation was found
   */
  boolean update(Simulation simulation);

  /**
   * Stores what a simulation is called from the given moment on, or that it is called nothing. This
   * is apart from {@link #update}, which does not touch the name: a simulation that is running
   * stores its progress all the time, and must not put back the name it started with.
   *
   * @return whether the simulation was found
   */
  boolean rename(UUID id, Optional<String> name, Instant at);

  /** What a simulation is called now; nothing if it has no name, or is not kept. */
  Optional<String> nameOf(UUID id);

  /** Finds a simulation by its id. */
  Optional<Simulation> find(UUID id);

  /** All simulations, the newest first. */
  List<Simulation> findAll();

  /**
   * Some of the simulations, the newest first: what remains after leaving out the first {@code
   * offset} of them, and of that at most {@code limit}.
   *
   * @param statuses the statuses to look in; empty for every status
   */
  List<Simulation> findPage(Collection<SimulationStatus> statuses, int limit, long offset);

  /**
   * How many simulations there are.
   *
   * @param statuses the statuses to look in; empty for every status
   */
  long count(Collection<SimulationStatus> statuses);

  /** The simulations in a status, the oldest first: the order in which they wait their turn. */
  List<Simulation> findByStatus(SimulationStatus status);

  /**
   * Removes a simulation, together with its run summaries and snapshot records.
   *
   * @return whether the simulation was found
   */
  boolean delete(UUID id);
}
