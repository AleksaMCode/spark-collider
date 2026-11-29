package io.github.aleksamcode.collider.spark;

import io.github.aleksamcode.collider.engine.Particle;
import io.github.aleksamcode.collider.engine.Rng;
import java.util.Iterator;
import java.util.random.RandomGenerator;
import org.apache.spark.api.java.function.Function2;
import scala.Tuple2;

/**
 * Gives every particle a random target partition, as the key of a pair. Shuffling by that key mixes
 * the beam, so particles meet different partners in every run.
 *
 * @param partitions number of partitions to spread the particles over
 * @param seed the simulation seed
 * @param run the run being prepared
 * @param stream key of the random stream to use
 */
record AssignRandomPartition(int partitions, long seed, long run, long stream)
    implements Function2<Integer, Iterator<Particle>, Iterator<Tuple2<Integer, Particle>>> {

  @Override
  public Iterator<Tuple2<Integer, Particle>> call(Integer index, Iterator<Particle> particles) {
    return new Keyed(particles, partitions, Rng.forStream(seed, run, stream, index));
  }

  /** Pairs each particle with a random partition as it is read, without buffering. */
  private static final class Keyed implements Iterator<Tuple2<Integer, Particle>> {

    private final Iterator<Particle> particles;
    private final int partitions;
    private final RandomGenerator rng;

    Keyed(Iterator<Particle> particles, int partitions, RandomGenerator rng) {
      this.particles = particles;
      this.partitions = partitions;
      this.rng = rng;
    }

    @Override
    public boolean hasNext() {
      return particles.hasNext();
    }

    @Override
    public Tuple2<Integer, Particle> next() {
      return new Tuple2<>(rng.nextInt(partitions), particles.next());
    }
  }
}
