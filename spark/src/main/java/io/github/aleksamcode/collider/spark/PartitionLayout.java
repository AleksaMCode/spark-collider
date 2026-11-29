package io.github.aleksamcode.collider.spark;

import java.util.List;
import java.util.stream.IntStream;

/**
 * How a number of particles is divided over partitions. The sizes are the ones Spark itself uses
 * when it splits a list with {@code parallelize}, so a beam saved from a runner and loaded again
 * with the same number of partitions lands in the same layout.
 */
final class PartitionLayout {

  private PartitionLayout() {}

  /** Number of particles in partition {@code index} when {@code total} are split evenly. */
  static int size(long total, int partitions, int index) {
    long start = index * total / partitions;
    long end = (index + 1) * total / partitions;
    return Math.toIntExact(end - start);
  }

  /** The partition indexes 0, 1, ..., {@code partitions - 1}. */
  static List<Integer> indexes(int partitions) {
    return IntStream.range(0, partitions).boxed().toList();
  }
}
