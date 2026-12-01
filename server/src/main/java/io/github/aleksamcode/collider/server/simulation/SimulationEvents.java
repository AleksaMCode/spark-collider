package io.github.aleksamcode.collider.server.simulation;

import io.github.aleksamcode.collider.engine.RunSummary;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Passes on what happens to simulations to whoever asked to be told. The simulation service reports
 * every change here, and knows nothing about who is listening.
 *
 * <p>A listener that fails does not disturb the simulation or the other listeners: its failure is
 * logged, and that is all.
 */
public final class SimulationEvents {

  private static final Logger LOG = LoggerFactory.getLogger(SimulationEvents.class);

  private final List<SimulationListener> listeners = new CopyOnWriteArrayList<>();

  /** Adds a listener, which is told about everything that happens from now on. */
  public void subscribe(SimulationListener listener) {
    listeners.add(Objects.requireNonNull(listener, "listener"));
  }

  /** Reports that a simulation was created or changed. */
  void changed(Simulation simulation) {
    tell(listener -> listener.onChanged(simulation));
  }

  /** Reports that a simulation completed a run. */
  void runCompleted(UUID simulationId, RunSummary summary, RunTiming timing) {
    tell(listener -> listener.onRunCompleted(simulationId, summary, timing));
  }

  /** Reports that the beam of a simulation was saved. */
  void snapshotSaved(UUID simulationId, SnapshotRecord snapshot) {
    tell(listener -> listener.onSnapshotSaved(simulationId, snapshot));
  }

  /** Reports that a simulation was removed. */
  void removed(UUID simulationId) {
    tell(listener -> listener.onRemoved(simulationId));
  }

  // Listeners are foreign code, so any runtime exception from one has to be contained here.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private void tell(Consumer<SimulationListener> event) {
    for (SimulationListener listener : listeners) {
      try {
        event.accept(listener);
      } catch (RuntimeException e) {
        LOG.error("A listener failed while being told about a simulation", e);
      }
    }
  }
}
