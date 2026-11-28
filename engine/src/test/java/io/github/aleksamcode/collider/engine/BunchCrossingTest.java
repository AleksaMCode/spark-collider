package io.github.aleksamcode.collider.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class BunchCrossingTest {

  private static final ScalingParameters DEFAULTS = ScalingParameters.defaults();

  /** Particles with distinct charges, so each one can be recognised after a collision. */
  private static Particle[] beamOf(int size) {
    Particle[] beam = new Particle[size];
    for (int i = 0; i < size; i++) {
      beam[i] = Particle.of(1.0, (i + 1.0) / (size + 1.0));
    }
    return beam;
  }

  /** Counts how often each charge takes part in a collision, per crossing. */
  private static final class Recorder implements CollisionListener {
    final Map<Integer, Map<Double, Integer>> collisionsByCrossing = new HashMap<>();
    final List<CollisionOutcome> outcomes = new ArrayList<>();

    @Override
    public void onCollision(int crossing, CollisionOutcome outcome) {
      outcomes.add(outcome);
      Map<Double, Integer> counts =
          collisionsByCrossing.computeIfAbsent(crossing, c -> new HashMap<>());
      counts.merge(outcome.first().charge(), 1, Integer::sum);
      counts.merge(outcome.second().charge(), 1, Integer::sum);
    }
  }

  @Test
  void everyParticleCollidesExactlyOncePerCrossingInAnEvenBeam() {
    Particle[] beam = beamOf(10);
    Recorder recorder = new Recorder();

    BunchCrossing.run(beam, 7, DEFAULTS, Rng.create(1), recorder);

    assertThat(recorder.outcomes).hasSize(7 * 5);
    assertThat(recorder.collisionsByCrossing).containsOnlyKeys(1, 2, 3, 4, 5, 6, 7);
    for (Map<Double, Integer> counts : recorder.collisionsByCrossing.values()) {
      assertThat(counts).hasSize(10);
      assertThat(counts.values()).containsOnly(1);
    }
  }

  @Test
  void oneParticleCollidesTwicePerCrossingInAnOddBeam() {
    Particle[] beam = beamOf(9);
    Recorder recorder = new Recorder();

    BunchCrossing.run(beam, 20, DEFAULTS, Rng.create(2), recorder);

    assertThat(recorder.outcomes).hasSize(20 * 5);
    for (Map<Double, Integer> counts : recorder.collisionsByCrossing.values()) {
      assertThat(counts).hasSize(9);
      assertThat(counts.values()).containsOnly(1, 2);
      assertThat(counts.values().stream().filter(count -> count == 2)).hasSize(1);
    }
  }

  @Test
  void particlesNeverCollideWithThemselves() {
    Recorder recorder = new Recorder();

    BunchCrossing.run(beamOf(3), 200, DEFAULTS, Rng.create(3), recorder);

    assertThat(recorder.outcomes)
        .allSatisfy(o -> assertThat(o.first().charge()).isNotEqualTo(o.second().charge()));
  }

  @Test
  void keepsEveryParticleAndOnlyAddsEnergy() {
    Particle[] beam = beamOf(101);

    BunchCrossing.run(beam, 5, DEFAULTS, Rng.create(4), CollisionListener.NONE);

    assertThat(beam).hasSize(101);
    assertThat(beam).extracting(Particle::charge).doesNotHaveDuplicates();
    assertThat(beam).allSatisfy(p -> assertThat(p.energy()).isGreaterThan(1.0));
  }

  @Test
  void pairingsChangeFromCrossingToCrossing() {
    Recorder recorder = new Recorder();

    BunchCrossing.run(beamOf(50), 2, DEFAULTS, Rng.create(5), recorder);

    Set<List<Double>> firstCrossingPairs = pairsOf(recorder.outcomes.subList(0, 25));
    Set<List<Double>> secondCrossingPairs = pairsOf(recorder.outcomes.subList(25, 50));
    assertThat(firstCrossingPairs).hasSize(25);
    assertThat(secondCrossingPairs).hasSize(25).isNotEqualTo(firstCrossingPairs);
  }

  /**
   * The pairs that collided, each as its two charges in ascending order. Which particle came first
   * in a collision, and the order of the collisions, make no difference to the result.
   */
  private static Set<List<Double>> pairsOf(List<CollisionOutcome> outcomes) {
    return outcomes.stream()
        .map(outcome -> {
          double first = outcome.first().charge();
          double second = outcome.second().charge();
          return List.of(Math.min(first, second), Math.max(first, second));
        })
        .collect(Collectors.toSet());
  }

  @Test
  void theSameSeedGivesTheSameResult() {
    Particle[] first = beamOf(33);
    Particle[] second = beamOf(33);

    BunchCrossing.run(first, 10, DEFAULTS, Rng.create(99), CollisionListener.NONE);
    BunchCrossing.run(second, 10, DEFAULTS, Rng.create(99), CollisionListener.NONE);

    assertThat(first).containsExactly(second);
  }

  @Test
  void fewerThanTwoParticlesAreLeftAlone() {
    Particle[] single = {Particle.of(1.0, 0.5)};
    Particle[] empty = {};

    BunchCrossing.run(single, 10, DEFAULTS, Rng.create(1), CollisionListener.NONE);
    BunchCrossing.run(empty, 10, DEFAULTS, Rng.create(1), CollisionListener.NONE);

    assertThat(single).containsExactly(Particle.of(1.0, 0.5));
  }
}
