package io.github.aleksamcode.collider.server.spark;

import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.server.simulation.BeamSession;
import io.github.aleksamcode.collider.spark.ParquetBeamStore;
import io.github.aleksamcode.collider.spark.SparkBeamRunner;

/** A beam held on Spark by a {@link SparkBeamRunner}. */
final class SparkBeamSession implements BeamSession {

  private final SparkBeamRunner runner;
  private final ParquetBeamStore store;

  SparkBeamSession(SparkBeamRunner runner, ParquetBeamStore store) {
    this.runner = runner;
    this.store = store;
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
    return runner.runOnce();
  }

  @Override
  public void save(String location) {
    store.save(runner, location);
  }

  @Override
  public void close() {
    runner.close();
  }
}
