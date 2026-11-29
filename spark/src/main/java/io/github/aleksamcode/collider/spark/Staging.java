package io.github.aleksamcode.collider.spark;

import org.apache.spark.api.java.JavaRDD;
import org.apache.spark.storage.StorageLevel;

/**
 * Computes an RDD into the cache without leaving anything behind if that fails.
 *
 * <p>When a job fails part-way, the partitions that did finish stay cached, and nothing refers to
 * them any more. Spark would only remove them once its cleaner notices, some time later.
 */
final class Staging {

  private Staging() {}

  /**
   * Caches the RDD and computes it by counting its elements.
   *
   * @param staged the RDD to compute; it must not have a storage level yet
   * @param level the storage level to cache it at
   * @param onFailure releases whatever else was prepared for this RDD, such as a broadcast; run
   *     only if computing fails, after the RDD has been removed from the cache
   * @return the number of elements
   */
  static long cacheAndCount(JavaRDD<?> staged, StorageLevel level, Runnable onFailure) {
    staged.persist(level);
    boolean computed = false;
    try {
      long count = staged.count();
      computed = true;
      return count;
    } finally {
      if (!computed) {
        staged.unpersist(false);
        onFailure.run();
      }
    }
  }
}
