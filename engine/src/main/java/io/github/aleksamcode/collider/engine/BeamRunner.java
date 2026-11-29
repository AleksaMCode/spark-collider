package io.github.aleksamcode.collider.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * Runs a simulation one run at a time. This is the only view of a simulation that callers need: how
 * the beam is stored and processed is up to the implementation.
 */
public interface BeamRunner {

  /**
   * Executes the next run: bunch crossings, then selection and decay.
   *
   * @throws RunListenerException if a listener failed; the run has still completed, and the
   *     exception carries its summary
   * @throws IllegalStateException if called from a {@link RunListener} while it is being told about
   *     a run; the beam is left unchanged
   */
  RunSummary runOnce();

  /**
   * Executes {@code runs} runs and returns their summaries in order.
   *
   * @throws RunListenerException if a listener failed; the runs before it and the run it was told
   *     about have completed, and no further runs are started
   */
  default List<RunSummary> run(int runs) {
    List<RunSummary> summaries = new ArrayList<>(runs);
    for (int i = 0; i < runs; i++) {
      summaries.add(runOnce());
    }
    return summaries;
  }

  /** Number of runs executed so far. */
  int completedRuns();

  /** Current number of particles in the beam. */
  long beamSize();

  /** A copy of the current beam. */
  List<Particle> snapshot();

  /** Adds particles to the beam. The beam keeps its new size in later runs. */
  void inject(List<Particle> particles);

  void addListener(RunListener listener);
}
