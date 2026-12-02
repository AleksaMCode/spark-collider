package io.github.aleksamcode.collider.bench;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Describes where a benchmark runs, as JSON on the standard output: the processor, the memory, and
 * the versions of what it runs on. Numbers are worth little without them.
 *
 * <p>What it cannot see from where it runs is given to it as settings of the form {@code
 * name=value}, and written out with the rest: the commit, the date, how the cluster is set up.
 */
public final class Environment {

  /** Where Linux says what processor it runs on. */
  private static final Path PROCESSOR = Path.of("/proc/cpuinfo");

  private static final String MODEL = "model name";
  private static final String UNKNOWN = "unknown";

  private Environment() {}

  /** Writes the description. */
  // The standard output is not this program's to close.
  @SuppressWarnings("PMD.CloseResource")
  public static void main(String[] args) throws IOException {
    PrintStream out = System.out;
    out.println(describe(Arguments.parse(args).all(), PROCESSOR));
  }

  static String describe(Map<String, String> given, Path processor) throws IOException {
    Map<String, Object> described = new LinkedHashMap<>(given);
    described.put("processor", model(processor));
    described.put("processors", Runtime.getRuntime().availableProcessors());
    described.put("memoryBytes", memory());
    described.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
    described.put("java", System.getProperty("java.vendor") + " " + Runtime.version());
    described.put("spark", org.apache.spark.package$.MODULE$.SPARK_VERSION());
    return new ObjectMapper()
        .enable(SerializationFeature.INDENT_OUTPUT)
        .writeValueAsString(described);
  }

  /** The name of the processor, or "unknown" where the system does not say it in this way. */
  private static String model(Path processor) throws IOException {
    if (!Files.isReadable(processor)) {
      return UNKNOWN;
    }
    try (Stream<String> lines = Files.lines(processor, StandardCharsets.UTF_8)) {
      return lines
          .filter(line -> line.startsWith(MODEL))
          .map(line -> line.substring(line.indexOf(':') + 1).trim())
          .findFirst()
          .orElse(UNKNOWN);
    }
  }

  /** The memory of the machine, or of the container this runs in if that has less. */
  private static long memory() {
    if (ManagementFactory.getOperatingSystemMXBean()
        instanceof com.sun.management.OperatingSystemMXBean system) {
      return system.getTotalMemorySize();
    }
    return -1;
  }
}
