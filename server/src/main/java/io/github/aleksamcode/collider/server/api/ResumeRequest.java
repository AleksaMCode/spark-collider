package io.github.aleksamcode.collider.server.api;

import io.avaje.validation.constraints.Positive;
import io.avaje.validation.constraints.Valid;
import org.jspecify.annotations.Nullable;

/**
 * Asks for a simulation to be continued.
 *
 * @param targetRuns the run to stop at from now on; leave out to keep the current target. A
 *     simulation that finished needs a higher target to have anything left to do.
 */
@Valid
public record ResumeRequest(@Nullable @Positive Integer targetRuns) {}
