package io.github.aleksamcode.collider.engine;

/**
 * Observes a runner: it is told about every run as soon as the run has finished.
 *
 * <p>Every listener is told about every completed run, even if another listener fails. A listener
 * that throws does not undo the run; the runner reports the failure in a {@link
 * RunListenerException} after all listeners have been notified.
 */
@FunctionalInterface
public interface RunListener {

  /** Called once for each completed run, in run order. */
  void onRunCompleted(RunSummary summary);
}
