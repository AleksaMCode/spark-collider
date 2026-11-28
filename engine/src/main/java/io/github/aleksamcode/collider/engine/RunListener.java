package io.github.aleksamcode.collider.engine;

/** Observes a runner: it is told about every run as soon as the run has finished. */
@FunctionalInterface
public interface RunListener {

  void onRunCompleted(RunSummary summary);
}
