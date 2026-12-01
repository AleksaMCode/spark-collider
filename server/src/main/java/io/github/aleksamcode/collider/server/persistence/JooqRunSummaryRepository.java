package io.github.aleksamcode.collider.server.persistence;

import static io.github.aleksamcode.collider.server.persistence.jooq.Tables.RUN_SUMMARY;

import io.github.aleksamcode.collider.engine.ChargeHistogram;
import io.github.aleksamcode.collider.engine.CollisionEvent;
import io.github.aleksamcode.collider.engine.DecayMode;
import io.github.aleksamcode.collider.engine.Particle;
import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.server.persistence.jooq.tables.records.RunSummaryRecord;
import io.github.aleksamcode.collider.server.simulation.RunSummaryRepository;
import io.github.aleksamcode.collider.server.simulation.RunTiming;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.JSONB;

/** Keeps run summaries in the {@code run_summary} table. */
public final class JooqRunSummaryRepository implements RunSummaryRepository {

  private final DSLContext dsl;

  /** Creates a repository that runs its queries through the given context. */
  public JooqRunSummaryRepository(DSLContext dsl) {
    this.dsl = Objects.requireNonNull(dsl, "dsl");
  }

  @Override
  public void save(UUID simulationId, RunSummary summary, RunTiming timing) {
    OffsetDateTime completedAt = timing.completedAt().atOffset(ZoneOffset.UTC);
    Long[] histogram = summary.chargeHistogram().counts().toArray(Long[]::new);
    JSONB sample = Json.write(summary.sample());
    JSONB collisions = Json.write(summary.exampleCollisions());
    dsl.insertInto(RUN_SUMMARY)
        .set(RUN_SUMMARY.SIMULATION_ID, simulationId)
        .set(RUN_SUMMARY.RUN, summary.run())
        .set(RUN_SUMMARY.PARTICLE_COUNT, summary.particleCount())
        .set(RUN_SUMMARY.MEAN_ENERGY, summary.meanEnergy())
        .set(RUN_SUMMARY.MAX_ENERGY, summary.maxEnergy())
        .set(RUN_SUMMARY.TOTAL_ENERGY, summary.totalEnergy())
        .set(RUN_SUMMARY.MEAN_CHARGE, summary.meanCharge())
        .set(RUN_SUMMARY.CHARGE_HISTOGRAM, histogram)
        .set(RUN_SUMMARY.DECAY_MODE, summary.decayMode().name())
        .set(RUN_SUMMARY.SAMPLE, sample)
        .set(RUN_SUMMARY.EXAMPLE_COLLISIONS, collisions)
        .set(RUN_SUMMARY.DURATION_MS, timing.took().toMillis())
        .set(RUN_SUMMARY.COMPLETED_AT, completedAt)
        .onConflict(RUN_SUMMARY.SIMULATION_ID, RUN_SUMMARY.RUN)
        .doUpdate()
        .set(RUN_SUMMARY.PARTICLE_COUNT, summary.particleCount())
        .set(RUN_SUMMARY.MEAN_ENERGY, summary.meanEnergy())
        .set(RUN_SUMMARY.MAX_ENERGY, summary.maxEnergy())
        .set(RUN_SUMMARY.TOTAL_ENERGY, summary.totalEnergy())
        .set(RUN_SUMMARY.MEAN_CHARGE, summary.meanCharge())
        .set(RUN_SUMMARY.CHARGE_HISTOGRAM, histogram)
        .set(RUN_SUMMARY.DECAY_MODE, summary.decayMode().name())
        .set(RUN_SUMMARY.SAMPLE, sample)
        .set(RUN_SUMMARY.EXAMPLE_COLLISIONS, collisions)
        .set(RUN_SUMMARY.DURATION_MS, timing.took().toMillis())
        .set(RUN_SUMMARY.COMPLETED_AT, completedAt)
        .execute();
  }

  @Override
  public Map<Integer, RunTiming> timings(UUID simulationId) {
    Map<Integer, RunTiming> timings = new TreeMap<>();
    dsl.select(RUN_SUMMARY.RUN, RUN_SUMMARY.DURATION_MS, RUN_SUMMARY.COMPLETED_AT)
        .from(RUN_SUMMARY)
        .where(RUN_SUMMARY.SIMULATION_ID.eq(simulationId))
        .and(RUN_SUMMARY.DURATION_MS.isNotNull())
        .and(RUN_SUMMARY.COMPLETED_AT.isNotNull())
        .forEach(row ->
            timings.put(
                row.value1(),
                new RunTiming(Duration.ofMillis(row.value2()), row.value3().toInstant())));
    return timings;
  }

  @Override
  public List<RunSummary> findAll(UUID simulationId) {
    return dsl.selectFrom(RUN_SUMMARY)
        .where(RUN_SUMMARY.SIMULATION_ID.eq(simulationId))
        .orderBy(RUN_SUMMARY.RUN)
        .fetch(JooqRunSummaryRepository::toSummary);
  }

  @Override
  public Optional<RunSummary> find(UUID simulationId, int run) {
    return dsl.selectFrom(RUN_SUMMARY)
        .where(RUN_SUMMARY.SIMULATION_ID.eq(simulationId))
        .and(RUN_SUMMARY.RUN.eq(run))
        .fetchOptional()
        .map(JooqRunSummaryRepository::toSummary);
  }

  private static RunSummary toSummary(RunSummaryRecord row) {
    return new RunSummary(
        row.getRun(),
        row.getParticleCount(),
        row.getMeanEnergy(),
        row.getMaxEnergy(),
        row.getTotalEnergy(),
        row.getMeanCharge(),
        new ChargeHistogram(List.of(row.getChargeHistogram())),
        DecayMode.valueOf(row.getDecayMode()),
        Json.readList(row.getSample(), Particle.class),
        Json.readList(row.getExampleCollisions(), CollisionEvent.class));
  }
}
