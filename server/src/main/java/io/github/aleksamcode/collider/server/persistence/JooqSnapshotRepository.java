package io.github.aleksamcode.collider.server.persistence;

import static io.github.aleksamcode.collider.server.persistence.jooq.Tables.BEAM_SNAPSHOT;

import io.github.aleksamcode.collider.server.simulation.SnapshotRecord;
import io.github.aleksamcode.collider.server.simulation.SnapshotRepository;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;

/** Keeps snapshot records in the {@code beam_snapshot} table. */
public final class JooqSnapshotRepository implements SnapshotRepository {

  private final DSLContext dsl;

  /** Creates a repository that runs its queries through the given context. */
  public JooqSnapshotRepository(DSLContext dsl) {
    this.dsl = Objects.requireNonNull(dsl, "dsl");
  }

  @Override
  public void save(SnapshotRecord snapshot) {
    OffsetDateTime createdAt = snapshot.createdAt().atOffset(ZoneOffset.UTC);
    dsl.insertInto(BEAM_SNAPSHOT)
        .set(BEAM_SNAPSHOT.SIMULATION_ID, snapshot.simulationId())
        .set(BEAM_SNAPSHOT.RUN, snapshot.run())
        .set(BEAM_SNAPSHOT.LOCATION, snapshot.location())
        .set(BEAM_SNAPSHOT.PARTICLE_COUNT, snapshot.particleCount())
        .set(BEAM_SNAPSHOT.CREATED_AT, createdAt)
        .onConflict(BEAM_SNAPSHOT.SIMULATION_ID, BEAM_SNAPSHOT.RUN)
        .doUpdate()
        .set(BEAM_SNAPSHOT.LOCATION, snapshot.location())
        .set(BEAM_SNAPSHOT.PARTICLE_COUNT, snapshot.particleCount())
        .set(BEAM_SNAPSHOT.CREATED_AT, createdAt)
        .execute();
  }

  @Override
  public Optional<SnapshotRecord> latest(UUID simulationId) {
    return dsl.selectFrom(BEAM_SNAPSHOT)
        .where(BEAM_SNAPSHOT.SIMULATION_ID.eq(simulationId))
        .orderBy(BEAM_SNAPSHOT.RUN.desc())
        .limit(1)
        .fetchOptional()
        .map(row ->
            new SnapshotRecord(
                row.getSimulationId(),
                row.getRun(),
                row.getLocation(),
                row.getParticleCount(),
                row.getCreatedAt().toInstant()));
  }

  @Override
  public void deleteBefore(UUID simulationId, int run) {
    dsl.deleteFrom(BEAM_SNAPSHOT)
        .where(BEAM_SNAPSHOT.SIMULATION_ID.eq(simulationId))
        .and(BEAM_SNAPSHOT.RUN.lt(run))
        .execute();
  }
}
