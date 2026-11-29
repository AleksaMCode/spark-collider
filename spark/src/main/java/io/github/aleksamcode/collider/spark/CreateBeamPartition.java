package io.github.aleksamcode.collider.spark;

import io.github.aleksamcode.collider.engine.BeamSource;
import io.github.aleksamcode.collider.engine.Particle;
import io.github.aleksamcode.collider.engine.Rng;
import java.util.Iterator;
import org.apache.spark.api.java.function.Function2;

/**
 * Creates one partition of a new beam on an executor, so the first beam never has to exist on the
 * driver.
 *
 * @param source creates the particles
 * @param beamSize size of the whole beam
 * @param partitions number of partitions the beam is split into
 * @param seed the simulation seed
 * @param stream key of the random stream to use
 */
record CreateBeamPartition(BeamSource source, long beamSize, int partitions, long seed, long stream)
    implements Function2<Integer, Iterator<Integer>, Iterator<Particle>> {

  @Override
  public Iterator<Particle> call(Integer index, Iterator<Integer> ignored) {
    int count = PartitionLayout.size(beamSize, partitions, index);
    return source.create(count, Rng.forStream(seed, 0, stream, index)).iterator();
  }
}
