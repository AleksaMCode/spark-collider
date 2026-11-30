package io.github.aleksamcode.collider.server.simulation;

import io.github.aleksamcode.collider.engine.RunSummary;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Keeps what each run of a simulation reported. */
public interface RunSummaryRepository {

  /** Stores the summary of a run, replacing one already kept for that run. */
  void save(UUID simulationId, RunSummary summary);

  /** The summaries of a simulation, in run order. */
  List<RunSummary> findAll(UUID simulationId);

  /** The summary of one run. */
  Optional<RunSummary> find(UUID simulationId, int run);
}
