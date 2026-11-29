package io.github.aleksamcode.collider.spark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import io.github.aleksamcode.collider.engine.BeamSource;
import io.github.aleksamcode.collider.engine.DecayMode;
import io.github.aleksamcode.collider.engine.IdenticalDecay;
import io.github.aleksamcode.collider.engine.LocalBeamRunner;
import io.github.aleksamcode.collider.engine.MixedDecay;
import io.github.aleksamcode.collider.engine.Particle;
import io.github.aleksamcode.collider.engine.Rng;
import io.github.aleksamcode.collider.engine.RunSummary;
import io.github.aleksamcode.collider.engine.SelectionWeight;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.engine.SummaryOptions;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.apache.spark.api.java.JavaRDD;
import org.apache.spark.api.java.JavaSparkContext;
import org.apache.spark.storage.StorageLevel;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Runs simulations on a Spark context local to the test JVM, with two worker threads. */
class SparkBeamRunnerTest {

  private static final SparkRunnerOptions FOUR_PARTITIONS = new SparkRunnerOptions(4);

  /** Switched on by one test to make code running on the executors fail. */
  private static final AtomicBoolean FAIL_ON_EXECUTORS = new AtomicBoolean();

  private static JavaSparkContext spark;

  @BeforeAll
  static void startSpark() {
    spark = LocalSpark.start("spark-collider-tests");
  }

  @AfterAll
  static void stopSpark() {
    spark.close();
  }

  private static SimulationConfig.Builder config() {
    return SimulationConfig.builder()
        .beamSize(1_001)
        .numberOfSeeds(200)
        .runs(5)
        .crossingsPerRun(10)
        .seed(2026);
  }

  private static SparkBeamRunner runner(SimulationConfig config) {
    return new SparkBeamRunner(spark, config, SummaryOptions.defaults(), FOUR_PARTITIONS);
  }

  @Test
  void sameConfigurationGivesExactlyTheSameSimulation() {
    try (SparkBeamRunner first = runner(config().build());
        SparkBeamRunner second = runner(config().build())) {
      assertThat(first.run(3)).isEqualTo(second.run(3));
      assertThat(first.snapshot()).isEqualTo(second.snapshot());
    }
  }

  @Test
  void differentSeedsGiveDifferentSimulations() {
    try (SparkBeamRunner first = runner(config().build());
        SparkBeamRunner second = runner(config().seed(2027).build())) {
      assertThat(first.run(2)).isNotEqualTo(second.run(2));
    }
  }

  @Test
  void firstBeamComesFromTheConfiguredSource() {
    SimulationConfig config = config().source(new BeamSource.Fixed(2.0, 0.4)).build();
    try (SparkBeamRunner runner = runner(config)) {
      assertThat(runner.beamSize()).isEqualTo(1_001);
      assertThat(runner.beam().getNumPartitions()).isEqualTo(4);
      assertThat(runner.snapshot()).hasSize(1_001).containsOnly(Particle.of(2.0, 0.4));
    }
  }

  @Test
  void beamKeepsItsSizeAndRunsAreCounted() {
    try (SparkBeamRunner runner = runner(config().build())) {
      List<RunSummary> summaries = runner.run(4);

      assertThat(summaries).extracting(RunSummary::run).containsExactly(1, 2, 3, 4);
      assertThat(summaries).extracting(RunSummary::particleCount).containsOnly(1_001L);
      assertThat(runner.completedRuns()).isEqualTo(4);
      assertThat(runner.beamSize()).isEqualTo(1_001);
      assertThat(runner.snapshot()).hasSize(1_001);
    }
  }

  @Test
  void summaryDescribesTheBeamAfterItsCrossings() {
    SimulationConfig config =
        config().source(new BeamSource.Fixed(1.0, 0.3)).decay(new IdenticalDecay()).build();
    try (SparkBeamRunner runner = runner(config)) {
      RunSummary summary = runner.runOnce();

      assertThat(summary.run()).isEqualTo(1);
      assertThat(summary.meanCharge()).isCloseTo(0.3, within(1e-12));
      assertThat(summary.chargeHistogram().total()).isEqualTo(1_001);
      assertThat(summary.chargeHistogram().counts().get(6)).isEqualTo(1_001);
      assertThat(summary.totalEnergy()).isCloseTo(summary.meanEnergy() * 1_001, within(1e-6));
      assertThat(summary.decayMode()).isEqualTo(DecayMode.IDENTICAL);
      assertThat(summary.sample()).hasSize(1_001);
      assertThat(summary.exampleCollisions()).hasSize(8);
    }
  }

  @Test
  void everyParticleCollidesInEveryCrossing() {
    // Every particle has charge 0.3, so each collision gives both particles 2.55950822 (see the
    // same calculation in LocalBeamRunnerTest). After 10 crossings a particle that collided once
    // per crossing has gained 25.5950822; one that was the odd particle out has gained more.
    SimulationConfig config =
        config().source(new BeamSource.Fixed(1.0, 0.3)).decay(new IdenticalDecay()).build();
    try (SparkBeamRunner runner = runner(config)) {
      RunSummary summary = runner.runOnce();

      double once = 1.0 + 10 * 2.55950822;
      assertThat(summary.sample())
          .allSatisfy(particle -> assertThat(particle.energy()).isGreaterThan(once - 1e-6));
      assertThat(summary.maxEnergy()).isLessThan(1.0 + 20 * 2.55950822 + 1e-6);
      assertThat(summary.meanEnergy()).isBetween(once - 1e-6, once + 0.5);
    }
  }

  @Test
  void sampleAndExampleCollisionsRespectTheirLimits() {
    SummaryOptions options = new SummaryOptions(50, 3, 10);
    try (SparkBeamRunner runner =
        new SparkBeamRunner(spark, config().build(), options, FOUR_PARTITIONS)) {
      RunSummary summary = runner.runOnce();

      assertThat(summary.sample()).hasSize(50);
      assertThat(summary.exampleCollisions()).hasSize(3);
      assertThat(summary.chargeHistogram().binCount()).isEqualTo(10);
    }
  }

  @Test
  void resultsStayCloseToTheLocalRunner() {
    // The runners pair particles differently and can differ slightly in collision count, so
    // their results are compared loosely, not expected to match.
    SimulationConfig config =
        config()
            .beamSize(4_000)
            .numberOfSeeds(1_000)
            .crossingsPerRun(20)
            .decay(new IdenticalDecay())
            .build();
    RunSummary local = new LocalBeamRunner(config).run(15).getLast();

    try (SparkBeamRunner runner = runner(config)) {
      RunSummary distributed = runner.run(15).getLast();

      assertThat(distributed.meanCharge()).isCloseTo(local.meanCharge(), within(0.05));
      assertThat(distributed.meanEnergy() / local.meanEnergy()).isCloseTo(1.0, within(0.05));
    }
  }

  @Test
  void runnerUsesTheConfiguredSelectionWeight() {
    SelectionWeight lowChargeOnly = particle -> particle.charge() < 0.1 ? 1.0 : 0.0;
    SimulationConfig config =
        config().selectionWeight(lowChargeOnly).decay(new IdenticalDecay()).build();
    try (SparkBeamRunner runner = runner(config)) {
      runner.runOnce();

      assertThat(runner.snapshot())
          .hasSize(1_001)
          .allSatisfy(particle -> assertThat(particle.charge()).isLessThan(0.1));
    }
  }

  @Test
  void weightsWhoseSumOverflowsStillSelectInProportion() {
    // Each weight is a valid double, but two of them already add up to infinity.
    SelectionWeight hugeForLowCharge = particle -> particle.charge() < 0.1 ? 1e308 : 0.0;
    SimulationConfig config =
        config().selectionWeight(hugeForLowCharge).decay(new IdenticalDecay()).build();
    try (SparkBeamRunner runner = runner(config)) {
      runner.runOnce();

      assertThat(runner.snapshot())
          .hasSize(1_001)
          .allSatisfy(particle -> assertThat(particle.charge()).isLessThan(0.1));
    }
  }

  @Test
  void equalHugeWeightsSelectUniformly() {
    SimulationConfig config =
        config().selectionWeight(particle -> 1e308).decay(new IdenticalDecay()).build();
    try (SparkBeamRunner runner = runner(config)) {
      runner.runOnce();

      // 200 seeds drawn uniformly from 1,001 particles: many different ones survive.
      assertThat(Set.copyOf(runner.snapshot())).hasSizeGreaterThan(100);
    }
  }

  @Test
  void selectionIsUniformWhenNoParticleHasWeight() {
    SimulationConfig config =
        config().selectionWeight(particle -> 0.0).decay(new IdenticalDecay()).build();
    try (SparkBeamRunner runner = runner(config)) {
      runner.runOnce();

      // 200 seeds drawn uniformly from 1,001 particles: many different ones survive.
      assertThat(Set.copyOf(runner.snapshot())).hasSizeGreaterThan(100);
    }
  }

  @ParameterizedTest
  @EnumSource(DecayMode.class)
  void everyDecayModeKeepsTheBeamSize(DecayMode mode) {
    try (SparkBeamRunner runner = runner(config().decay(mode.createDecay(0.3)).build())) {
      runner.run(2);

      assertThat(runner.snapshot()).hasSize(1_001);
    }
  }

  @Test
  void mixedDecayReportsTheModeUsedInEachRun() {
    try (SparkBeamRunner runner = runner(config().decay(new MixedDecay(0.1)).build())) {
      Set<DecayMode> used =
          runner.run(12).stream()
              .map(RunSummary::decayMode)
              .collect(Collectors.toCollection(() -> EnumSet.noneOf(DecayMode.class)));

      assertThat(used).hasSizeGreaterThan(1).doesNotContain(DecayMode.MIXED);
    }
  }

  @Test
  void listenersReceiveEverySummaryInOrder() {
    try (SparkBeamRunner runner = runner(config().build())) {
      List<RunSummary> received = new ArrayList<>();
      runner.addListener(received::add);

      List<RunSummary> returned = runner.run(3);

      assertThat(received).isEqualTo(returned);
    }
  }

  @Test
  void injectedParticlesStayInTheBeam() {
    try (SparkBeamRunner runner = runner(config().build())) {
      runner.run(2);

      runner.inject(new BeamSource.Fixed(1.0, 0.5).create(99, Rng.create(1)));

      assertThat(runner.beamSize()).isEqualTo(1_100);
      assertThat(runner.runOnce().particleCount()).isEqualTo(1_100);
      assertThat(runner.beamSize()).isEqualTo(1_100);
      assertThat(runner.snapshot()).hasSize(1_100);
    }
  }

  @Test
  void simulationCanContinueFromSavedBeam() {
    List<RunSummary> expected;
    try (SparkBeamRunner uninterrupted = runner(config().build())) {
      expected = uninterrupted.run(4).subList(2, 4);
    }
    List<Particle> saved;
    try (SparkBeamRunner firstHalf = runner(config().build())) {
      firstHalf.run(2);
      saved = firstHalf.snapshot();
    }

    try (SparkBeamRunner resumed =
        new SparkBeamRunner(
            spark,
            config().build(),
            SummaryOptions.defaults(),
            FOUR_PARTITIONS,
            spark.parallelize(saved, 4),
            2)) {
      assertThat(resumed.beamSize()).isEqualTo(1_001);
      assertThat(resumed.run(2)).isEqualTo(expected);
    }
  }

  @Test
  void runCanBeRetriedAfterFailureOnTheExecutors() {
    SelectionWeight sometimesFailing =
        particle -> {
          if (FAIL_ON_EXECUTORS.get()) {
            throw new IllegalStateException("executor failed on purpose");
          }
          return particle.energy();
        };
    SimulationConfig config = config().selectionWeight(sometimesFailing).build();
    RunSummary expected;
    try (SparkBeamRunner undisturbed = runner(config)) {
      expected = undisturbed.runOnce();
    }

    try (SparkBeamRunner runner = runner(config)) {
      FAIL_ON_EXECUTORS.set(true);
      try {
        assertThatThrownBy(runner::runOnce).hasMessageContaining("executor failed on purpose");
      } finally {
        FAIL_ON_EXECUTORS.set(false);
      }
      assertThat(runner.completedRuns()).isZero();
      assertThat(runner.beamSize()).isEqualTo(1_001);

      // The beam was left as it was, so the same run gives the result it would have given.
      assertThat(runner.runOnce()).isEqualTo(expected);
    }
  }

  @Test
  void injectedSimulationContinuesInTheSameLayout() {
    // 200 particles fill two of the four partitions asked for. Injecting 200 more must not
    // change that when the simulation is continued from a saved beam.
    SimulationConfig config = config().beamSize(200).numberOfSeeds(50).build();
    List<Particle> injected = new BeamSource.Fixed(1.0, 0.5).create(200, Rng.create(1));
    RunSummary expected;
    try (SparkBeamRunner uninterrupted = runner(config)) {
      uninterrupted.runOnce();
      uninterrupted.inject(injected);
      expected = uninterrupted.runOnce();
    }
    JavaRDD<Particle> saved;
    try (SparkBeamRunner firstPart = runner(config)) {
      firstPart.runOnce();
      firstPart.inject(injected);
      saved = inSameLayout(firstPart.beam().glom().collect());
    }

    try (SparkBeamRunner resumed =
        new SparkBeamRunner(spark, config, SummaryOptions.defaults(), FOUR_PARTITIONS, saved, 1)) {
      assertThat(resumed.beamSize()).isEqualTo(400);
      assertThat(resumed.runOnce()).isEqualTo(expected);
    }
  }

  /** Rebuilds a beam with the same particles in the same partitions. */
  private static JavaRDD<Particle> inSameLayout(List<List<Particle>> partitions) {
    JavaRDD<Particle> beam = spark.parallelize(partitions.get(0), 1);
    for (List<Particle> partition : partitions.subList(1, partitions.size())) {
      beam = beam.union(spark.parallelize(partition, 1));
    }
    return beam;
  }

  @Test
  void savedBeamMayAlreadyBeCached() {
    List<RunSummary> expected;
    try (SparkBeamRunner uninterrupted = runner(config().build())) {
      expected = uninterrupted.run(4).subList(2, 4);
    }
    List<Particle> saved;
    try (SparkBeamRunner firstHalf = runner(config().build())) {
      firstHalf.run(2);
      saved = firstHalf.snapshot();
    }
    // cache() gives the RDD a storage level different from the one the runner would choose.
    JavaRDD<Particle> cached = spark.parallelize(saved, 4).cache();

    try (SparkBeamRunner resumed =
        new SparkBeamRunner(
            spark, config().build(), SummaryOptions.defaults(), FOUR_PARTITIONS, cached, 2)) {
      assertThat(resumed.run(2)).isEqualTo(expected);
    }

    // The caller cached it, so it is still the caller's to release.
    assertThat(cached.getStorageLevel()).isEqualTo(StorageLevel.MEMORY_ONLY());
    cached.unpersist();
  }

  @Test
  void runnerReleasesSavedBeamItCachedItself() {
    JavaRDD<Particle> saved =
        spark.parallelize(new BeamSource.Fixed(1.0, 0.5).create(500, Rng.create(1)), 4);

    try (SparkBeamRunner resumed =
        new SparkBeamRunner(
            spark, config().build(), SummaryOptions.defaults(), FOUR_PARTITIONS, saved, 0)) {
      assertThat(saved.getStorageLevel()).isEqualTo(StorageLevel.MEMORY_AND_DISK());

      resumed.runOnce();
    }

    assertThat(saved.getStorageLevel()).isEqualTo(StorageLevel.NONE());
  }

  @Test
  void rejectedSavedBeamKeepsTheCallersCache() {
    SimulationConfig config = config().build();
    SummaryOptions options = SummaryOptions.defaults();
    JavaRDD<Particle> single = spark.parallelize(List.of(Particle.of(1.0, 0.5)), 1).cache();

    assertThatIllegalArgumentException()
        .isThrownBy(() -> new SparkBeamRunner(spark, config, options, FOUR_PARTITIONS, single, 2));

    assertThat(single.getStorageLevel()).isEqualTo(StorageLevel.MEMORY_ONLY());
    single.unpersist();
  }

  @Test
  void snapshotRejectsNegativeRunCount() {
    JavaRDD<Particle> beam = spark.parallelize(List.of(Particle.of(1.0, 0.5)), 1);

    assertThat(new BeamSnapshot(beam, 4).completedRuns()).isEqualTo(4);
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new BeamSnapshot(beam, -1))
        .withMessageContaining("completedRuns");
  }

  @Test
  void savedBeamNeedsAtLeastTwoParticles() {
    SimulationConfig config = config().build();
    SummaryOptions options = SummaryOptions.defaults();
    JavaRDD<Particle> single = spark.parallelize(List.of(Particle.of(1.0, 0.5)), 1);

    assertThatIllegalArgumentException()
        .isThrownBy(() -> new SparkBeamRunner(spark, config, options, FOUR_PARTITIONS, single, 2))
        .withMessageContaining("at least 2 particles");
  }

  @Test
  void injectingNothingLeavesTheBeamUnchanged() {
    try (SparkBeamRunner runner = runner(config().build())) {
      List<Particle> before = runner.snapshot();

      runner.inject(List.of());

      assertThat(runner.beamSize()).isEqualTo(1_001);
      assertThat(runner.snapshot()).isEqualTo(before);
    }
  }

  @Test
  void smallBeamRunsInOnePartition() {
    SimulationConfig config = SimulationConfig.builder().seed(7).build();
    try (SparkBeamRunner runner = runner(config)) {
      assertThat(runner.beam().getNumPartitions()).isEqualTo(1);

      List<RunSummary> summaries = runner.run(3);

      assertThat(summaries).extracting(RunSummary::particleCount).containsOnly(50L);
      assertThat(runner.snapshot()).hasSize(50);
    }
  }

  @Test
  void optionsLimitPartitionsToWhatTheBeamCanFill() {
    SparkRunnerOptions options = new SparkRunnerOptions(8);

    assertThat(options.partitionsFor(1_000_000)).isEqualTo(8);
    assertThat(options.partitionsFor(500)).isEqualTo(5);
    assertThat(options.partitionsFor(50)).isEqualTo(1);
    assertThatIllegalArgumentException().isThrownBy(() -> new SparkRunnerOptions(0));
  }

  @Test
  void partitionSizesAddUpToTheBeam() {
    int total = 0;
    for (int index = 0; index < 7; index++) {
      int size = PartitionLayout.size(1_001, 7, index);
      assertThat(size).isBetween(143, 144);
      total += size;
    }

    assertThat(total).isEqualTo(1_001);
    assertThat(PartitionLayout.indexes(3)).containsExactly(0, 1, 2);
  }
}
