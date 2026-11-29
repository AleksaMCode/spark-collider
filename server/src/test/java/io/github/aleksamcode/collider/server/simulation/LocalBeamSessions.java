package io.github.aleksamcode.collider.server.simulation;

import io.github.aleksamcode.collider.engine.LocalBeamRunner;
import io.github.aleksamcode.collider.engine.Particle;
import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.engine.SummaryOptions;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntConsumer;

/**
 * Beam sessions for tests: beams are run by the engine's single-threaded runner, and snapshots are
 * kept in memory. A test can step in before any run, and can make closing a session fail.
 */
public final class LocalBeamSessions implements BeamSessions {

  /** A saved beam. */
  record Saved(List<Particle> beam, int completedRuns) {}

  private final Map<String, Saved> saved = new ConcurrentHashMap<>();
  private final List<Integer> savedRuns = new ArrayList<>();
  private final List<Integer> partitionsAsked = new ArrayList<>();
  private IntConsumer beforeRun = _ -> {};
  private boolean closingFails;
  private boolean deletingFails;
  private Runnable beforeDelete = () -> {};
  private Runnable whileClosing = () -> {};
  private IntConsumer beforeSave = _ -> {};
  private int opened;
  private int closed;

  /** Sets what happens just before each run starts; it is given the number of that run. */
  public void beforeRun(IntConsumer action) {
    this.beforeRun = action;
  }

  void makeClosingFail() {
    this.closingFails = true;
  }

  /** Makes removing a snapshot fail, as when the storage cannot be reached. */
  public void makeDeletingFail() {
    this.deletingFails = true;
  }

  /** Sets what happens while a session is being closed. */
  void whileClosing(Runnable action) {
    this.whileClosing = action;
  }

  /** Sets what happens just before a snapshot is saved; it is given the runs completed. */
  void beforeSave(IntConsumer action) {
    this.beforeSave = action;
  }

  /** Sets what happens while a snapshot is being removed, before it is gone. */
  void beforeDelete(Runnable action) {
    this.beforeDelete = action;
  }

  /** Makes removing a snapshot work again. */
  void makeDeletingWork() {
    this.deletingFails = false;
  }

  Map<String, Saved> saved() {
    return saved;
  }

  /** The number of completed runs at each save, in the order the saves happened. */
  List<Integer> savedRuns() {
    return savedRuns;
  }

  List<Integer> partitionsAsked() {
    return partitionsAsked;
  }

  int opened() {
    return opened;
  }

  int closed() {
    return closed;
  }

  @Override
  public BeamSession open(
      SimulationConfig config, SummaryOptions options, int partitions, Optional<String> snapshot) {
    opened++;
    partitionsAsked.add(partitions);
    LocalBeamRunner runner =
        snapshot
            .map(location -> {
              Saved beam = saved.get(location);
              if (beam == null) {
                throw new IllegalArgumentException("There is no beam snapshot at " + location);
              }
              return new LocalBeamRunner(config, options, beam.beam(), beam.completedRuns());
            })
            .orElseGet(() -> new LocalBeamRunner(config, options));
    return new Session(runner);
  }

  @Override
  public void deleteSnapshot(String location) {
    beforeDelete.run();
    if (deletingFails) {
      throw new UncheckedIOException(new IOException("the storage cannot be reached"));
    }
    saved.remove(location);
  }

  private final class Session implements BeamSession {

    private final LocalBeamRunner runner;

    Session(LocalBeamRunner runner) {
      this.runner = runner;
    }

    @Override
    public int completedRuns() {
      return runner.completedRuns();
    }

    @Override
    public long beamSize() {
      return runner.beamSize();
    }

    @Override
    public RunSummary runOnce() {
      beforeRun.accept(runner.completedRuns() + 1);
      return runner.runOnce();
    }

    @Override
    public void save(String location) {
      beforeSave.accept(runner.completedRuns());
      saved.put(location, new Saved(runner.snapshot(), runner.completedRuns()));
      savedRuns.add(runner.completedRuns());
    }

    @Override
    public void close() {
      closed++;
      whileClosing.run();
      if (closingFails) {
        throw new IllegalStateException("closing failed");
      }
    }
  }
}
