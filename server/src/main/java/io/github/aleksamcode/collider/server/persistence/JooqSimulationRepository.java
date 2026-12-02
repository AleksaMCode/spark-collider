package io.github.aleksamcode.collider.server.persistence;

import static io.github.aleksamcode.collider.server.persistence.jooq.Tables.SIMULATION;

import io.github.aleksamcode.collider.server.persistence.jooq.tables.records.SimulationRecord;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import io.github.aleksamcode.collider.server.simulation.SimulationRepository;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec;
import io.github.aleksamcode.collider.server.simulation.SimulationStatus;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

/** Keeps simulations in the {@code simulation} table. */
public final class JooqSimulationRepository implements SimulationRepository {

  private final DSLContext dsl;

  /** Creates a repository that runs its queries through the given context. */
  public JooqSimulationRepository(DSLContext dsl) {
    this.dsl = Objects.requireNonNull(dsl, "dsl");
  }

  @Override
  public void insert(Simulation simulation) {
    dsl.insertInto(SIMULATION)
        .set(SIMULATION.ID, simulation.id())
        .set(SIMULATION.SPEC, Json.write(simulation.spec()))
        .set(SIMULATION.STATUS, simulation.status().name())
        .set(SIMULATION.COMPLETED_RUNS, simulation.completedRuns())
        .set(SIMULATION.TARGET_RUNS, simulation.targetRuns())
        .set(SIMULATION.ERROR, simulation.error().orElse(null))
        .set(SIMULATION.CREATED_AT, toDatabase(simulation.createdAt()))
        .set(SIMULATION.UPDATED_AT, toDatabase(simulation.updatedAt()))
        .set(SIMULATION.NAME, simulation.name().orElse(null))
        .execute();
  }

  @Override
  public boolean update(Simulation simulation) {
    return dsl.update(SIMULATION)
            .set(SIMULATION.STATUS, simulation.status().name())
            .set(SIMULATION.COMPLETED_RUNS, simulation.completedRuns())
            .set(SIMULATION.TARGET_RUNS, simulation.targetRuns())
            .set(SIMULATION.ERROR, simulation.error().orElse(null))
            .set(SIMULATION.UPDATED_AT, toDatabase(simulation.updatedAt()))
            .where(SIMULATION.ID.eq(simulation.id()))
            .execute()
        > 0;
  }

  @Override
  public boolean rename(UUID id, Optional<String> name, Instant at) {
    return dsl.update(SIMULATION)
            .set(SIMULATION.NAME, name.orElse(null))
            .set(SIMULATION.UPDATED_AT, toDatabase(at))
            .where(SIMULATION.ID.eq(id))
            .execute()
        > 0;
  }

  @Override
  public Optional<String> nameOf(UUID id) {
    return dsl.select(SIMULATION.NAME)
        .from(SIMULATION)
        .where(SIMULATION.ID.eq(id))
        .fetchOptional(SIMULATION.NAME);
  }

  @Override
  public Optional<Simulation> find(UUID id) {
    return dsl.selectFrom(SIMULATION)
        .where(SIMULATION.ID.eq(id))
        .fetchOptional()
        .map(JooqSimulationRepository::toSimulation);
  }

  @Override
  public List<Simulation> findAll() {
    return dsl.selectFrom(SIMULATION)
        .orderBy(SIMULATION.CREATED_AT.desc(), SIMULATION.ID)
        .fetch(JooqSimulationRepository::toSimulation);
  }

  @Override
  public List<Simulation> findPage(Collection<SimulationStatus> statuses, int limit, long offset) {
    return dsl.selectFrom(SIMULATION)
        .where(in(statuses))
        .orderBy(SIMULATION.CREATED_AT.desc(), SIMULATION.ID)
        .limit(limit)
        .offset(offset)
        .fetch(JooqSimulationRepository::toSimulation);
  }

  @Override
  public long count(Collection<SimulationStatus> statuses) {
    return dsl.fetchCount(SIMULATION, in(statuses));
  }

  private static Condition in(Collection<SimulationStatus> statuses) {
    if (statuses.isEmpty()) {
      return DSL.noCondition();
    }
    return SIMULATION.STATUS.in(statuses.stream().map(SimulationStatus::name).toList());
  }

  @Override
  public List<Simulation> findByStatus(SimulationStatus status) {
    return dsl.selectFrom(SIMULATION)
        .where(SIMULATION.STATUS.eq(status.name()))
        .orderBy(SIMULATION.CREATED_AT, SIMULATION.ID)
        .fetch(JooqSimulationRepository::toSimulation);
  }

  @Override
  public boolean delete(UUID id) {
    return dsl.deleteFrom(SIMULATION).where(SIMULATION.ID.eq(id)).execute() > 0;
  }

  private static Simulation toSimulation(SimulationRecord row) {
    return new Simulation(
        row.getId(),
        Json.read(row.getSpec(), SimulationSpec.class),
        SimulationStatus.valueOf(row.getStatus()),
        row.getCompletedRuns(),
        row.getTargetRuns(),
        Optional.ofNullable(row.getError()),
        row.getCreatedAt().toInstant(),
        row.getUpdatedAt().toInstant(),
        Optional.ofNullable(row.getName()));
  }

  private static OffsetDateTime toDatabase(Instant time) {
    return time.atOffset(ZoneOffset.UTC);
  }
}
