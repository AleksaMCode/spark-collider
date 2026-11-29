package io.github.aleksamcode.collider.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class LocalBeamRunnerTest {

  private static SimulationConfig.Builder config() {
    return SimulationConfig.builder()
        .beamSize(501)
        .numberOfSeeds(100)
        .runs(5)
        .crossingsPerRun(10)
        .seed(2026);
  }

  @Test
  void theSameConfigurationGivesExactlyTheSameSimulation() {
    LocalBeamRunner first = new LocalBeamRunner(config().build());
    LocalBeamRunner second = new LocalBeamRunner(config().build());

    assertThat(first.run(5)).isEqualTo(second.run(5));
    assertThat(first.snapshot()).isEqualTo(second.snapshot());
  }

  @Test
  void differentSeedsGiveDifferentSimulations() {
    LocalBeamRunner first = new LocalBeamRunner(config().build());
    LocalBeamRunner second = new LocalBeamRunner(config().seed(2027).build());

    assertThat(first.run(2)).isNotEqualTo(second.run(2));
  }

  @Test
  void summaryDescribesTheBeamAfterItsCrossings() {
    SimulationConfig config =
        config().source(new BeamSource.Fixed(1.0, 0.3)).decay(new IdenticalDecay()).build();
    LocalBeamRunner runner = new LocalBeamRunner(config);

    RunSummary summary = runner.runOnce();

    assertThat(summary.run()).isEqualTo(1);
    assertThat(summary.particleCount()).isEqualTo(501);
    assertThat(summary.meanCharge()).isCloseTo(0.3, within(1e-12));
    assertThat(summary.chargeHistogram().binCount()).isEqualTo(20);
    assertThat(summary.chargeHistogram().total()).isEqualTo(501);
    assertThat(summary.chargeHistogram().counts().get(6)).isEqualTo(501);
    assertThat(summary.meanEnergy()).isGreaterThan(1.0);
    assertThat(summary.maxEnergy()).isGreaterThanOrEqualTo(summary.meanEnergy());
    assertThat(summary.totalEnergy()).isCloseTo(summary.meanEnergy() * 501, within(1e-6));
    assertThat(summary.decayMode()).isEqualTo(DecayMode.IDENTICAL);
  }

  @Test
  void equalParticlesGainTheHandComputedEnergy() {
    // Every particle has charge 0.3, so each collision is a 50/50 split with
    // scale = 1 − (0.5 · σ(15 · −0.2) + 0.5 · σ(15 · −0.4))
    //       = 1 − (0.5 · 0.04742587 + 0.5 · 0.00247262) = 0.97505075
    // and each particle gains 2.625 · 0.97505075 = 2.55950822 per crossing.
    SimulationConfig config =
        config()
            .beamSize(500)
            .source(new BeamSource.Fixed(1.0, 0.3))
            .decay(new IdenticalDecay())
            .crossingsPerRun(4)
            .build();

    RunSummary summary = new LocalBeamRunner(config).runOnce();

    assertThat(summary.meanEnergy()).isCloseTo(1.0 + 4 * 2.55950822, within(1e-6));
    assertThat(summary.maxEnergy()).isCloseTo(summary.meanEnergy(), within(1e-9));
  }

  @Test
  void sampleAndExampleCollisionsRespectTheirLimits() {
    SummaryOptions options = new SummaryOptions(50, 3, 10);
    LocalBeamRunner runner = new LocalBeamRunner(config().build(), options);

    RunSummary summary = runner.runOnce();

    assertThat(summary.sample()).hasSize(50);
    assertThat(summary.exampleCollisions()).hasSize(3);
    assertThat(summary.exampleCollisions())
        .allSatisfy(event -> assertThat(event.crossing()).isBetween(1, 10));
    assertThat(summary.chargeHistogram().binCount()).isEqualTo(10);
  }

  @Test
  void smallBeamIsSampledCompletely() {
    LocalBeamRunner runner = new LocalBeamRunner(config().beamSize(20).numberOfSeeds(5).build());

    assertThat(runner.runOnce().sample()).hasSize(20);
  }

  @Test
  void theBeamKeepsItsSizeAndRunsAreCounted() {
    LocalBeamRunner runner = new LocalBeamRunner(config().build());

    List<RunSummary> summaries = runner.run(4);

    assertThat(summaries).extracting(RunSummary::run).containsExactly(1, 2, 3, 4);
    assertThat(runner.completedRuns()).isEqualTo(4);
    assertThat(runner.beamSize()).isEqualTo(501);
    assertThat(runner.snapshot()).hasSize(501);
  }

  @Test
  void identicalDecayOnlyKeepsParticlesThatExistedBeforeIt() {
    SimulationConfig config = config().decay(new IdenticalDecay()).build();
    LocalBeamRunner runner = new LocalBeamRunner(config);
    Set<Double> initialCharges =
        runner.snapshot().stream().map(Particle::charge).collect(Collectors.toSet());

    runner.run(3);

    // Collisions never change charge and identical decay only copies seeds.
    assertThat(runner.snapshot())
        .allSatisfy(particle -> assertThat(initialCharges).contains(particle.charge()));
    assertThat(runner.snapshot().stream().map(Particle::charge).distinct())
        .hasSizeLessThanOrEqualTo(100);
  }

  @Test
  void mixedDecayReportsTheModeUsedInEachRun() {
    LocalBeamRunner runner = new LocalBeamRunner(config().decay(new MixedDecay(0.1)).build());

    Set<DecayMode> used =
        runner.run(30).stream()
            .map(RunSummary::decayMode)
            .collect(Collectors.toCollection(() -> EnumSet.noneOf(DecayMode.class)));

    assertThat(used)
        .containsExactlyInAnyOrder(
            DecayMode.IDENTICAL, DecayMode.FLUCTUATION, DecayMode.PAIR_PRODUCTION);
  }

  @Test
  void listenersReceiveEverySummaryInOrder() {
    LocalBeamRunner runner = new LocalBeamRunner(config().build());
    List<RunSummary> received = new ArrayList<>();
    runner.addListener(received::add);

    List<RunSummary> returned = runner.run(3);

    assertThat(received).isEqualTo(returned);
  }

  @Test
  void failingListenerDoesNotStopLaterListeners() {
    LocalBeamRunner runner = new LocalBeamRunner(config().build());
    List<RunSummary> received = new ArrayList<>();
    IllegalStateException failure = new IllegalStateException("first listener failed");
    runner.addListener(summary -> {
      throw failure;
    });
    runner.addListener(received::add);

    RunListenerException thrown = catchThrowableOfType(RunListenerException.class, runner::runOnce);

    assertThat(thrown).hasCause(failure).hasNoSuppressedExceptions();
    assertThat(received).containsExactly(thrown.summary());
    assertThat(thrown.summary().run()).isEqualTo(1);
  }

  @Test
  void everyListenerFailureIsReported() {
    LocalBeamRunner runner = new LocalBeamRunner(config().build());
    IllegalStateException first = new IllegalStateException("first");
    IllegalArgumentException second = new IllegalArgumentException("second");
    List<RunSummary> received = new ArrayList<>();
    runner.addListener(summary -> {
      throw first;
    });
    runner.addListener(received::add);
    runner.addListener(summary -> {
      throw second;
    });

    RunListenerException thrown = catchThrowableOfType(RunListenerException.class, runner::runOnce);

    assertThat(thrown).hasCause(first).hasMessageContaining("2 listener(s) failed after run 1");
    assertThat(thrown.getSuppressed()).containsExactly(second);
    assertThat(received).hasSize(1);
  }

  @Test
  void runStillCountsWhenListenerFails() {
    LocalBeamRunner runner = new LocalBeamRunner(config().build());
    List<RunSummary> received = new ArrayList<>();
    runner.addListener(summary -> {
      if (summary.run() == 1) {
        throw new IllegalStateException("fails on the first run only");
      }
    });
    runner.addListener(received::add);

    RunListenerException thrown = catchThrowableOfType(RunListenerException.class, runner::runOnce);
    RunSummary second = runner.runOnce();

    List<RunSummary> expected = new LocalBeamRunner(config().build()).run(2);
    assertThat(runner.completedRuns()).isEqualTo(2);
    assertThat(List.of(thrown.summary(), second)).isEqualTo(expected);
    assertThat(received).isEqualTo(expected);
  }

  @Test
  void listenerCannotStartNestedRun() {
    LocalBeamRunner runner = new LocalBeamRunner(config().build());
    List<Integer> received = new ArrayList<>();
    runner.addListener(summary -> {
      if (summary.run() == 1) {
        runner.runOnce();
      }
    });
    runner.addListener(summary -> received.add(summary.run()));

    RunListenerException thrown = catchThrowableOfType(RunListenerException.class, runner::runOnce);

    assertThat(thrown).hasCauseInstanceOf(IllegalStateException.class);
    assertThat(thrown.summary().run()).isEqualTo(1);
    // The refused run changed nothing: the runner is where one ordinary run leaves it.
    LocalBeamRunner undisturbed = new LocalBeamRunner(config().build());
    undisturbed.runOnce();
    assertThat(runner.completedRuns()).isEqualTo(1);
    assertThat(runner.snapshot()).isEqualTo(undisturbed.snapshot());

    assertThat(runner.runOnce()).isEqualTo(undisturbed.runOnce());
    assertThat(received).containsExactly(1, 2);
  }

  @Test
  void runnerUsesTheConfiguredSelectionWeight() {
    // Only particles with a low charge carry any weight, so only they can seed the next run.
    SelectionWeight lowChargeOnly = particle -> particle.charge() < 0.1 ? 1.0 : 0.0;
    SimulationConfig config =
        config().selectionWeight(lowChargeOnly).decay(new IdenticalDecay()).build();
    LocalBeamRunner runner = new LocalBeamRunner(config);
    assertThat(runner.snapshot()).anyMatch(particle -> particle.charge() >= 0.1);

    runner.runOnce();

    assertThat(runner.snapshot())
        .hasSize(501)
        .allSatisfy(particle -> assertThat(particle.charge()).isLessThan(0.1));
  }

  @Test
  void injectedParticlesStayInTheBeam() {
    LocalBeamRunner runner = new LocalBeamRunner(config().build());
    runner.run(2);

    runner.inject(new BeamSource.Fixed(1.0, 0.5).create(99, Rng.create(1)));

    assertThat(runner.beamSize()).isEqualTo(600);
    assertThat(runner.runOnce().particleCount()).isEqualTo(600);
    assertThat(runner.beamSize()).isEqualTo(600);
  }

  @Test
  void simulationCanContinueFromSavedBeam() {
    LocalBeamRunner uninterrupted = new LocalBeamRunner(config().build());
    List<RunSummary> expected = uninterrupted.run(4).subList(2, 4);

    LocalBeamRunner firstHalf = new LocalBeamRunner(config().build());
    firstHalf.run(2);
    LocalBeamRunner resumed =
        new LocalBeamRunner(config().build(), SummaryOptions.defaults(), firstHalf.snapshot(), 2);

    assertThat(resumed.run(2)).isEqualTo(expected);
  }

  @Test
  void theHighestChargeDoesNotTakeOverTheBeam() {
    // The hawk–dove trade-off: with the default penalties, a beam that starts with charges
    // spread evenly over [0, 1) must not drift towards maximum charge.
    SimulationConfig config =
        config()
            .beamSize(2_000)
            .numberOfSeeds(500)
            .crossingsPerRun(20)
            .decay(new IdenticalDecay())
            .build();

    List<RunSummary> summaries = new LocalBeamRunner(config).run(30);

    assertThat(summaries.getLast().meanCharge()).isLessThan(0.6);
  }
}
