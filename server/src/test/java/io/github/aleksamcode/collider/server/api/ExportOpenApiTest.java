package io.github.aleksamcode.collider.server.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExportOpenApiTest {

  /** The copy of the description the web interface generates its client from. */
  private static final Path COMMITTED = Path.of("..", "web", "openapi.json");

  private static String withUnixLineEndings(String text) {
    return text.replace("\r\n", "\n");
  }

  @Test
  void descriptionTheWebInterfaceIsBuiltFromIsTheOneTheServerServes() throws IOException {
    String committed = Files.readString(COMMITTED, StandardCharsets.UTF_8);

    assertThat(withUnixLineEndings(committed))
        .as("web/openapi.json is out of date: run \"make api-client\" and commit the result")
        .isEqualTo(withUnixLineEndings(ExportOpenApi.document()));
  }

  @Test
  void descriptionIsWrittenToTheFileThatIsNamed(@TempDir Path folder) throws IOException {
    Path file = folder.resolve("openapi.json");

    ExportOpenApi.main(new String[] {file.toString()});

    assertThat(Files.readString(file, StandardCharsets.UTF_8))
        .isEqualTo(ExportOpenApi.document())
        .contains("/api/simulations");
  }

  @Test
  void fileToWriteHasToBeNamedAndWritable(@TempDir Path folder) {
    assertThatIllegalArgumentException().isThrownBy(() -> ExportOpenApi.main(new String[0]));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> ExportOpenApi.main(new String[] {"one", "two"}));
    // A folder cannot be written as a file.
    assertThatThrownBy(() -> ExportOpenApi.main(new String[] {folder.toString()}))
        .isInstanceOf(UncheckedIOException.class);
  }
}
