package io.github.aleksamcode.collider.spark;

import io.github.aleksamcode.collider.engine.Particle;
import io.github.aleksamcode.collider.engine.Rng;
import io.github.aleksamcode.collider.engine.SelectionWeight;
import io.github.aleksamcode.collider.engine.WeightedSelection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import org.apache.spark.api.java.function.Function2;

/**
 * Draws a partition's share of the seed particles. The driver decides how many seeds each partition
 * supplies, in proportion to the partitions' total weights; within a partition they are then drawn
 * in proportion to the particles' own weights. Together that is a draw proportional to weight
 * across the whole beam.
 *
 * @param weight gives each particle its weight
 * @param counts number of seeds to draw from each partition, by partition index
 * @param seed the simulation seed
 * @param run the run being executed
 * @param stream key of the random stream to use
 */
record DrawSeeds(SelectionWeight weight, List<Integer> counts, long seed, long run, long stream)
    implements Function2<Integer, Iterator<PartitionResult>, Iterator<Particle>> {

  DrawSeeds {
    counts = List.copyOf(counts);
  }

  @Override
  public Iterator<Particle> call(Integer index, Iterator<PartitionResult> results) {
    int count = counts.get(index);
    if (count == 0 || !results.hasNext()) {
      return Collections.emptyIterator();
    }
    List<Particle> particles = results.next().particles();
    return WeightedSelection.draw(particles, weight, count, Rng.forStream(seed, run, stream, index))
        .iterator();
  }
}
