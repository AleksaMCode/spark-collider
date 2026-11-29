package io.github.aleksamcode.collider.spark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.spark.api.java.JavaRDD;
import org.apache.spark.api.java.JavaSparkContext;
import org.apache.spark.storage.StorageLevel;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class StagingTest {

  private static JavaSparkContext spark;

  @BeforeAll
  static void startSpark() {
    spark = LocalSpark.start("spark-collider-staging-tests");
  }

  @AfterAll
  static void stopSpark() {
    spark.close();
  }

  @Test
  void failedRddIsRemovedFromTheCacheAndCleanedUp() {
    JavaRDD<Integer> failing =
        spark
            .parallelize(List.of(1, 2, 3, 4), 2)
            .map(value -> {
              if (value == 4) {
                throw new IllegalStateException("task failed on purpose");
              }
              return value;
            });
    AtomicBoolean cleanedUp = new AtomicBoolean();

    assertThatThrownBy(() ->
            Staging.cacheAndCount(
                failing, StorageLevel.MEMORY_AND_DISK(), () -> cleanedUp.set(true)))
        .hasMessageContaining("task failed on purpose");

    assertThat(failing.getStorageLevel()).isEqualTo(StorageLevel.NONE());
    assertThat(cleanedUp).isTrue();
  }

  @Test
  void computedRddStaysCachedWithoutCleanUp() {
    JavaRDD<Integer> rdd = spark.parallelize(List.of(1, 2, 3, 4), 2);
    AtomicBoolean cleanedUp = new AtomicBoolean();

    long count =
        Staging.cacheAndCount(rdd, StorageLevel.MEMORY_AND_DISK(), () -> cleanedUp.set(true));

    assertThat(count).isEqualTo(4);
    assertThat(rdd.getStorageLevel()).isEqualTo(StorageLevel.MEMORY_AND_DISK());
    assertThat(cleanedUp).isFalse();
    rdd.unpersist();
  }
}
