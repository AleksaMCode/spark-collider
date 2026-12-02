package io.github.aleksamcode.collider.bench;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EnvironmentTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  @TempDir private Path folder;

  @Test
  void describesTheMachineAndWhatItWasTold() throws IOException {
    Path processor = folder.resolve("cpuinfo");
    Files.writeString(
        processor,
        "processor\t: 0\nmodel name\t: Example CPU 9000 @ 3.00GHz\nmodel name\t: other\n",
        StandardCharsets.UTF_8);

    JsonNode described =
        JSON.readTree(Environment.describe(Map.of("commit", "abc1234"), processor));

    assertThat(described.get("commit").asText()).isEqualTo("abc1234");
    assertThat(described.get("processor").asText()).isEqualTo("Example CPU 9000 @ 3.00GHz");
    assertThat(described.get("processors").asInt()).isPositive();
    assertThat(described.get("memoryBytes").asLong()).isPositive();
    assertThat(described.get("java").asText()).contains(String.valueOf(Runtime.version()));
    assertThat(described.get("spark").asText()).startsWith("4.");
    assertThat(described.get("os").asText()).isNotBlank();
  }

  @Test
  void processorIsUnknownWhereTheSystemDoesNotNameIt() throws IOException {
    Path noModel = folder.resolve("cpuinfo");
    Files.writeString(noModel, "processor\t: 0\n", StandardCharsets.UTF_8);

    assertThat(JSON.readTree(Environment.describe(Map.of(), noModel)).get("processor").asText())
        .isEqualTo("unknown");
    assertThat(
            JSON.readTree(Environment.describe(Map.of(), folder.resolve("missing")))
                .get("processor")
                .asText())
        .isEqualTo("unknown");
  }

  @Test
  void runsFromTheCommandLine() {
    assertThatCode(() -> Environment.main(new String[] {"commit=abc1234"}))
        .doesNotThrowAnyException();
  }
}
