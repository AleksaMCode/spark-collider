package io.github.aleksamcode.collider.server.api;

import io.avaje.validation.constraints.NotNull;
import io.avaje.validation.constraints.Size;
import io.avaje.validation.constraints.Valid;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec;
import org.jspecify.annotations.Nullable;

/**
 * Asks for a simulation to be created.
 *
 * @param name what to call the simulation; leave out for a simulation without a name. The spaces
 *     around it are not kept, and a name of nothing but spaces is no name
 * @param spec the settings of the simulation
 */
@Valid
public record CreateRequest(
    @Nullable @Size(max = Simulation.MAX_NAME_LENGTH) String name,
    @Valid @NotNull SimulationSpec spec) {}
