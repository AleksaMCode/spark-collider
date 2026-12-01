package io.github.aleksamcode.collider.server.api;

import io.avaje.validation.constraints.Size;
import io.avaje.validation.constraints.Valid;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import org.jspecify.annotations.Nullable;

/**
 * Asks for a simulation to be called something else, or nothing.
 *
 * @param name what to call the simulation from now on; null, or left out, takes its name away. The
 *     spaces around it are not kept, and a name of nothing but spaces is no name
 */
@Valid
public record RenameRequest(@Nullable @Size(max = Simulation.MAX_NAME_LENGTH) String name) {}
