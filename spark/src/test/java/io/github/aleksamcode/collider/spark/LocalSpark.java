package io.github.aleksamcode.collider.spark;

import java.net.InetAddress;
import org.apache.spark.SparkConf;
import org.apache.spark.api.java.JavaSparkContext;

/** Creates the Spark context the unit tests run on: local to the test JVM, with two threads. */
final class LocalSpark {

  private LocalSpark() {}

  static JavaSparkContext start(String name) {
    // Keeps Spark on the loopback interface, so tests do not depend on the machine's network.
    String loopback = InetAddress.getLoopbackAddress().getHostAddress();
    SparkConf conf =
        new SparkConf()
            .setMaster("local[2]")
            .setAppName(name)
            .set("spark.ui.enabled", "false")
            .set("spark.driver.bindAddress", loopback)
            .set("spark.driver.host", loopback);
    return new JavaSparkContext(conf);
  }
}
