package io.github.aleksamcode.collider.engine;

import java.util.List;

/**
 * Thrown by a runner when one or more {@link RunListener}s failed while being told about a
 * completed run.
 *
 * <p>The run itself succeeded: the beam has advanced, and {@link #summary()} returns what the run
 * reported. Every listener was notified before this exception was thrown. The first listener
 * failure is the {@linkplain #getCause() cause}; any further ones are {@linkplain #getSuppressed()
 * suppressed} exceptions.
 */
public final class RunListenerException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final RunSummary summary;

  /**
   * Creates the exception for a completed run.
   *
   * @param summary the summary of the run the listeners were being told about
   * @param failures what the listeners threw, in notification order; must not be empty
   */
  public RunListenerException(RunSummary summary, List<RuntimeException> failures) {
    super(
        failures.size() + " listener(s) failed after run " + summary.run() + " completed",
        failures.getFirst());
    this.summary = summary;
    failures.stream().skip(1).forEach(this::addSuppressed);
  }

  /** The summary of the run, which completed despite the listener failures. */
  public RunSummary summary() {
    return summary;
  }
}
