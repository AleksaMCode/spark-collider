package io.github.aleksamcode.collider.server.simulation;

import io.github.aleksamcode.collider.engine.RunSummary;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** The three repositories kept in memory, behaving as the database ones do. */
public final class InMemoryStore
    implements SimulationRepository, RunSummaryRepository, SnapshotRepository {

  private final Map<UUID, Simulation> simulations = new ConcurrentHashMap<>();
  private final AtomicInteger failingFinds = new AtomicInteger();
  private final Set<UUID> vanishing = ConcurrentHashMap.newKeySet();
  private final AtomicInteger failingUpdates = new AtomicInteger();
  private final AtomicReference<Runnable> afterRead = new AtomicReference<>(() -> {});
  private final AtomicReference<Runnable> afterRunsRead = new AtomicReference<>(() -> {});
  private final Map<UUID, Map<Integer, RunSummary>> summaries = new ConcurrentHashMap<>();
  private final Map<UUID, Map<Integer, RunTiming>> timings = new ConcurrentHashMap<>();
  private final Map<UUID, Map<Integer, SnapshotRecord>> snapshots = new ConcurrentHashMap<>();

  @Override
  public void insert(Simulation simulation) {
    simulations.put(simulation.id(), simulation);
  }

  @Override
  public boolean update(Simulation simulation) {
    failIfAsked(failingUpdates);
    // As in the database, the name is not part of what is updated.
    return simulations.computeIfPresent(
            simulation.id(), (_, kept) -> simulation.withName(kept.name()))
        != null;
  }

  @Override
  public boolean rename(UUID id, Optional<String> name, Instant at) {
    return simulations.computeIfPresent(id, (_, kept) -> kept.renamed(name, at)) != null;
  }

  @Override
  public Optional<String> nameOf(UUID id) {
    Optional<String> name = Optional.ofNullable(simulations.get(id)).flatMap(Simulation::name);
    afterRead.get().run();
    return name;
  }

  @Override
  public Optional<Simulation> find(UUID id) {
    failIfAsked(failingFinds);
    Optional<Simulation> found = Optional.ofNullable(simulations.get(id));
    if (found.isPresent() && vanishing.remove(id)) {
      simulations.remove(id);
    }
    afterRead.get().run();
    return found;
  }

  @Override
  public Optional<RunSummary> find(UUID simulationId, int run) {
    return Optional.ofNullable(summaries.getOrDefault(simulationId, Map.of()).get(run));
  }

  @Override
  public List<Simulation> findAll() {
    return simulations.values().stream()
        .sorted(Comparator.comparing(Simulation::createdAt).reversed())
        .toList();
  }

  @Override
  public List<RunSummary> findAll(UUID simulationId) {
    List<RunSummary> found =
        new ArrayList<>(summaries.getOrDefault(simulationId, Map.of()).values());
    afterRunsRead.getAndSet(() -> {}).run();
    return found;
  }

  @Override
  public List<Simulation> findPage(Collection<SimulationStatus> statuses, int limit, long offset) {
    return findAll().stream()
        .filter(simulation -> statuses.isEmpty() || statuses.contains(simulation.status()))
        .skip(offset)
        .limit(limit)
        .toList();
  }

  @Override
  public long count(Collection<SimulationStatus> statuses) {
    return findAll().stream()
        .filter(simulation -> statuses.isEmpty() || statuses.contains(simulation.status()))
        .count();
  }

  @Override
  public List<Simulation> findByStatus(SimulationStatus status) {
    return simulations.values().stream()
        .filter(simulation -> simulation.status() == status)
        .sorted(Comparator.comparing(Simulation::createdAt))
        .toList();
  }

  @Override
  public boolean delete(UUID id) {
    summaries.remove(id);
    timings.remove(id);
    snapshots.remove(id);
    return simulations.remove(id) != null;
  }

  @Override
  public Map<Integer, RunTiming> timings(UUID simulationId) {
    Map<Integer, RunTiming> found = new TreeMap<>(timings.getOrDefault(simulationId, Map.of()));
    afterRunsRead.getAndSet(() -> {}).run();
    return found;
  }

  @Override
  public void save(UUID simulationId, RunSummary summary, RunTiming timing) {
    summaries.computeIfAbsent(simulationId, _ -> new TreeMap<>()).put(summary.run(), summary);
    timings.computeIfAbsent(simulationId, _ -> new TreeMap<>()).put(summary.run(), timing);
  }

  @Override
  public void save(SnapshotRecord snapshot) {
    snapshots
        .computeIfAbsent(snapshot.simulationId(), _ -> new TreeMap<>())
        .put(snapshot.run(), snapshot);
  }

  @Override
  public Optional<SnapshotRecord> latest(UUID simulationId) {
    return snapshotsOf(simulationId).stream().max(Comparator.comparingInt(SnapshotRecord::run));
  }

  @Override
  public void deleteBefore(UUID simulationId, int run) {
    snapshots.getOrDefault(simulationId, Map.of()).keySet().removeIf(saved -> saved < run);
  }

  /**
   * Makes a simulation disappear right after it is next found, as when it is removed by someone
   * else between two looks at it.
   */
  public void removeAfterNextFind(UUID id) {
    vanishing.add(id);
  }

  /**
   * Sets what happens right after a simulation or its name was read, on the thread that read it:
   * the moment at which someone else can change what was just read.
   */
  void afterRead(Runnable action) {
    afterRead.set(action);
  }

  /**
   * Sets what happens once, right after the summaries of the runs of a simulation or their timings
   * are next read, whichever comes first: the moment between the two reads of someone who reads
   * both, at which a run can complete.
   */
  public void afterNextReadOfRuns(Runnable action) {
    afterRunsRead.set(action);
  }

  /** Makes the next attempts to find a simulation fail, as when the database is down. */
  void failNextFinds(int count) {
    failingFinds.set(count);
  }

  /** Makes the next attempts to update a simulation fail, as when the database is down. */
  void failNextUpdates(int count) {
    failingUpdates.set(count);
  }

  private static void failIfAsked(AtomicInteger remaining) {
    if (remaining.getAndUpdate(left -> Math.max(0, left - 1)) > 0) {
      throw new IllegalStateException("the database cannot be reached");
    }
  }

  /** Every snapshot record kept for a simulation, in run order. */
  List<SnapshotRecord> snapshotsOf(UUID simulationId) {
    return new ArrayList<>(snapshots.getOrDefault(simulationId, Map.of()).values());
  }
}
