package io.github.aleksamcode.collider.server.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.UncheckedIOException;
import java.util.List;
import org.jooq.JSONB;

/** Turns values into the JSON kept in the database, and back. */
final class Json {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private Json() {}

  /** Writes a value as JSON. */
  static JSONB write(Object value) {
    try {
      return JSONB.valueOf(MAPPER.writeValueAsString(value));
    } catch (JsonProcessingException e) {
      throw new UncheckedIOException(
          "Could not write " + value.getClass().getName() + " as JSON", e);
    }
  }

  /** Reads a value from JSON. */
  static <T> T read(JSONB json, Class<T> type) {
    try {
      return MAPPER.readValue(json.data(), type);
    } catch (JsonProcessingException e) {
      throw new UncheckedIOException("Could not read " + type.getName() + " from JSON", e);
    }
  }

  /** Reads a list of values from a JSON array. */
  static <T> List<T> readList(JSONB json, Class<T> elementType) {
    try {
      return MAPPER.readValue(
          json.data(), MAPPER.getTypeFactory().constructCollectionType(List.class, elementType));
    } catch (JsonProcessingException e) {
      throw new UncheckedIOException(
          "Could not read a list of " + elementType.getName() + " from JSON", e);
    }
  }
}
