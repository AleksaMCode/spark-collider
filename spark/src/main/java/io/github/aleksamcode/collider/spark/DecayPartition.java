package io.github.aleksamcode.collider.spark;

import io.github.aleksamcode.collider.engine.Decay;
import io.github.aleksamcode.collider.engine.Particle;
import io.github.aleksamcode.collider.engine.Rng;
import java.util.Iterator;
import java.util.List;
import org.apache.spark.api.java.function.Function2;
import org.apache.spark.broadcast.Broadcast;

/**
 * Creates one partition of the next beam by letting the seed particles decay, using the same decay
 * code as the single-threaded runner.
 *
 * @param decay how seeds become new particles
 * @param seeds the seed particles, shared with every executor
 * @param beamSize size of the whole new beam
 * @param partitions number of partitions the beam is split into
 * @param seed the simulation seed
 * @param run the run being executed
 * @param stream key of the random stream to use
 */
record DecayPartition(
    Decay decay,
    Broadcast<List<Particle>> seeds,
    long beamSize,
    int partitions,
    long seed,
    long run,
    long stream)
    implements Function2<Integer, Iterator<Integer>, Iterator<Particle>> {

  @Override
  public Iterator<Particle> call(Integer index, Iterator<Integer> ignored) {
    int count = PartitionLayout.size(beamSize, partitions, index);
    return decay.decay(seeds.value(), count, Rng.forStream(seed, run, stream, index)).iterator();
  }
}
