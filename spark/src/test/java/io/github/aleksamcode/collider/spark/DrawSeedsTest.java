package io.github.aleksamcode.collider.spark;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.aleksamcode.collider.engine.EnergyWeight;
import io.github.aleksamcode.collider.engine.Particle;
import io.github.aleksamcode.collider.engine.Reservoir;
import io.github.aleksamcode.collider.engine.RunStatistics;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Exercises the seed-drawing function directly, as Spark would call it for one partition. */
class DrawSeedsTest {

  private static final List<Particle> PARTICLES =
      List.of(Particle.of(1.0, 0.1), Particle.of(2.0, 0.5), Particle.of(3.0, 0.9));

  /** Partition 0 supplies no seeds, partition 1 supplies five. */
  private static final DrawSeeds DRAW = new DrawSeeds(new EnergyWeight(), List.of(0, 5), 42, 1, 3);

  private static Iterator<PartitionResult> partition() {
    PartitionDigest digest =
        new PartitionDigest(
            new RunStatistics(20),
            new Reservoir<>(0),
            new Reservoir<>(0),
            WeightTotal.of(1.0, 2.0, 3.0),
            PARTICLES.size());
    return List.of(new PartitionResult(PARTICLES, digest)).iterator();
  }

  @Test
  void drawsTheRequestedNumberOfSeedsFromThePartition() {
    Iterator<Particle> seeds = DRAW.call(1, partition());

    assertThat(seeds).toIterable().hasSize(5).isSubsetOf(PARTICLES);
  }

  @Test
  void partitionAskedForNoSeedsSuppliesNone() {
    Iterator<Particle> seeds = DRAW.call(0, partition());

    assertThat(seeds).isExhausted();
  }

  @Test
  void emptyPartitionSuppliesNoSeeds() {
    Iterator<Particle> seeds = DRAW.call(1, Collections.emptyIterator());

    assertThat(seeds).isExhausted();
  }

  @Test
  void sameArgumentsDrawTheSameSeeds() {
    assertThat(DRAW.call(1, partition()))
        .toIterable()
        .containsExactlyElementsOf(() -> DRAW.call(1, partition()));
  }
}
