package io.github.aleksamcode.collider.server.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes the OpenAPI description of the API to a file, exactly as the server serves it, without
 * starting the server. The web interface generates its client from that file, which is committed,
 * so building the web interface needs no running server. Run it through "make api-client".
 */
public final class ExportOpenApi {

  private ExportOpenApi() {}

  /**
   * Writes the description.
   *
   * @param arguments the path of the file to write
   */
  public static void main(String[] arguments) {
    if (arguments.length != 1) {
      throw new IllegalArgumentException("Give the path of the file to write, and nothing else");
    }
    Path file = Path.of(arguments[0]);
    try {
      Files.writeString(file, document(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not write " + file, e);
    }
  }

  /**
   * The description as it is written to the file: what the server serves, laid out over lines with
   * its parts in a fixed order, so that a change to the API shows as a small change to the file.
   */
  static String document() {
    ObjectMapper json = new ObjectMapper().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    try {
      Object description = json.readValue(new OpenApiController().description(), Object.class);
      return json.writerWithDefaultPrettyPrinter().writeValueAsString(description) + "\n";
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("The OpenAPI description is not valid JSON", e);
    }
  }
}
