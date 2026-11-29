package io.github.aleksamcode.collider.spark;

import io.github.aleksamcode.collider.engine.CollisionEvent;
import io.github.aleksamcode.collider.engine.Particle;
import io.github.aleksamcode.collider.engine.Reservoir;
import io.github.aleksamcode.collider.engine.RunStatistics;
import java.io.Serializable;

/**
 * What one partition reports to the driver after its bunch crossings. It is small whatever the size
 * of the partition, so the driver can collect one from every partition.
 *
 * @param statistics statistics over the partition's particles
 * @param sample a uniform random sample of the partition's particles
 * @param collisions a uniform random sample of the partition's collisions
 * @param weight the total of the partition's selection weights
 * @param count the number of particles in the partition
 */
record PartitionDigest(
    RunStatistics statistics,
    Reservoir<Particle> sample,
    Reservoir<CollisionEvent> collisions,
    WeightTotal weight,
    long count)
    implements Serializable {}
