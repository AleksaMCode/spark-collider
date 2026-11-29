package io.github.aleksamcode.collider.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.random.RandomGenerator;

/**
 * Fixes the order of the steps in a run, so that every runner executes the same algorithm.
 *
 * <p>The steps are:
 *
 * <ol>
 *   <li>bunch crossings
 *   <li>measuring the beam
 *   <li>selecting the seeds
 *   <li>decay of the seeds into the next beam
 * </ol>
 *
 * <p>Subclasses decide how each step is carried out for the way they store the beam.
 */
public abstract class AbstractBeamRunner implements BeamRunner {

  /** Keys of the independent random streams within a run. */
  protected static final long STREAM_SOURCE = 0;

  protected static final long STREAM_CROSSINGS = 1;
  protected static final long STREAM_SAMPLING = 2;
  protected static final long STREAM_SELECTION = 3;
  protected static final long STREAM_DECAY = 4;
  protected static final long STREAM_DECAY_MODE = 5;
  protected static final long STREAM_INJECTION = 6;
  protected static final long STREAM_SHUFFLE = 7;

  protected final SimulationConfig config;
  protected final SummaryOptions options;
  private final List<RunListener> listeners = new CopyOnWriteArrayList<>();
  private int completedRuns;

  /** True from the start of a run until its listeners have all been notified. */
  private boolean runInProgress;

  protected AbstractBeamRunner(SimulationConfig config, SummaryOptions options, int completedRuns) {
    this.config = Objects.requireNonNull(config, "config");
    this.options = Objects.requireNonNull(options, "options");
    this.completedRuns = Checks.atLeast("completedRuns", completedRuns, 0);
  }

  @Override
  public final RunSummary runOnce() {
    // A listener that started a run from its callback would have that run delivered to the
    // listeners after it before they had seen the current one. Refuse before touching the beam.
    if (runInProgress) {
      throw new IllegalStateException(
          "A run cannot be started while another run is in progress or its listeners are being"
              + " notified");
    }
    runInProgress = true;
    try {
      int run = completedRuns + 1;
      Decay decay = config.decay().resolve(rng(run, STREAM_DECAY_MODE));

      runCrossings(run);
      BeamReport report = measure(run);
      List<Particle> seeds = selectSeeds(run);
      replaceBeam(run, seeds, decay);

      RunSummary summary = report.toSummary(run, decay.mode());
      // The run counts as completed before the listeners hear of it: the beam has already
      // advanced, and a failing listener must not leave the counter behind.
      completedRuns = run;
      notifyListeners(summary);
      return summary;
    } finally {
      runInProgress = false;
    }
  }

  /**
   * Tells every listener about the run. A listener that throws does not stop the others from being
   * told; the failures are collected and reported together once all have been notified.
   */
  // Listeners are foreign code, so any runtime exception from one has to be contained here.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private void notifyListeners(RunSummary summary) {
    List<RuntimeException> failures = new ArrayList<>();
    for (RunListener listener : listeners) {
      try {
        listener.onRunCompleted(summary);
      } catch (RuntimeException e) {
        failures.add(e);
      }
    }
    if (!failures.isEmpty()) {
      throw new RunListenerException(summary, failures);
    }
  }

  /** Runs all bunch crossings of this run. */
  protected abstract void runCrossings(int run);

  /** Measures the beam as it is after the bunch crossings. */
  protected abstract BeamReport measure(int run);

  /** Selects the seed particles of the next run. */
  protected abstract List<Particle> selectSeeds(int run);

  /** Replaces the beam with the particles the seeds decay into. */
  protected abstract void replaceBeam(int run, List<Particle> seeds, Decay decay);

  /** The random generator of one step of one run, derived from the simulation seed. */
  protected final RandomGenerator rng(int run, long stream) {
    return Rng.forStream(config.seed(), run, stream);
  }

  @Override
  public final int completedRuns() {
    return completedRuns;
  }

  @Override
  public final void addListener(RunListener listener) {
    listeners.add(Objects.requireNonNull(listener, "listener"));
  }
}
