package io.github.aleksamcode.collider.server.api;

import io.github.aleksamcode.collider.server.simulation.Simulation;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec;
import io.github.aleksamcode.collider.server.simulation.SimulationStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A simulation as the API shows it.
 *
 * @param id identifies the simulation
 * @param name what it is called; absent for a simulation without a name
 * @param status where it is in its life
 * @param completedRuns number of runs completed so far
 * @param targetRuns the run it stops at
 * @param error why it failed, in general terms; absent unless the status is FAILED. The details are
 *     in the server log.
 * @param createdAt when it was created
 * @param updatedAt when it last changed
 * @param spec the settings it was created with
 */
public record SimulationView(
    UUID id,
    @Nullable String name,
    SimulationStatus status,
    int completedRuns,
    int targetRuns,
    @Nullable String error,
    Instant createdAt,
    Instant updatedAt,
    SimulationSpec spec) {

  /** Shows a simulation. */
  public static SimulationView of(Simulation simulation) {
    return new SimulationView(
        simulation.id(),
        simulation.name().orElse(null),
        simulation.status(),
        simulation.completedRuns(),
        simulation.targetRuns(),
        simulation.error().orElse(null),
        simulation.createdAt(),
        simulation.updatedAt(),
        simulation.spec());
  }
}
