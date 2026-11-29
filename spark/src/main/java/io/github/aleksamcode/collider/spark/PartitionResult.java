package io.github.aleksamcode.collider.spark;

import io.github.aleksamcode.collider.engine.Particle;
import java.io.Serializable;
import java.util.List;

/**
 * A partition after its bunch crossings: the particles, which stay on the executor, and the digest
 * that goes to the driver.
 *
 * @param particles the partition's particles after the crossings
 * @param digest the summary of those particles
 */
record PartitionResult(List<Particle> particles, PartitionDigest digest) implements Serializable {

  PartitionResult {
    particles = List.copyOf(particles);
  }
}
