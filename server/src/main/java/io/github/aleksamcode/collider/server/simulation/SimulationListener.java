package io.github.aleksamcode.collider.server.simulation;

import io.github.aleksamcode.collider.engine.RunSummary;
import java.util.UUID;

/**
 * Is told about what happens to simulations, as it happens.
 *
 * <p>A listener is called on the thread that made the change, which for a running simulation is the
 * thread that runs it. It must return quickly and hand any slow work, such as writing to a network
 * connection, to a thread of its own.
 */
public interface SimulationListener {

  /**
   * A simulation was created, or its status, progress or target changed.
   *
   * @param simulation the simulation as it is now
   */
  void onChanged(Simulation simulation);

  /**
   * A simulation completed a run. This is followed by {@link #onChanged}, with the progress of the
   * simulation.
   *
   * @param simulationId the simulation that completed the run
   * @param summary what the run reported
   */
  void onRunCompleted(UUID simulationId, RunSummary summary, RunTiming timing);

  /**
   * A simulation was removed.
   *
   * @param simulationId the simulation that is gone
   */
  void onRemoved(UUID simulationId);
}
