package io.github.aleksamcode.collider.server.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OpenApiDocumentTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String KIND = "kind";
  private static final String TYPE = "type";

  /** The name of the schema of the union of shapes. */
  private static final String SHAPE = "Shape";

  private static final String GENERATED =
      "{\"servers\":[],\"paths\":{\"/shapes\":{"
          + "\"get\":{},"
          + "\"post\":{\"requestBody\":{\"content\":{\"application/json\":"
          + "{\"schema\":{\"$ref\":\"#/components/schemas/Shape\"}}}}},"
          + "\"put\":{\"requestBody\":{\"content\":{\"application/json\":"
          + "{\"schema\":{\"$ref\":\"#/components/schemas/Other\"}}}}}}},"
          + "\"components\":{\"schemas\":{\"Shape\":{\"type\":\"object\"}}}}";

  /** A union with a value of every kind that can be described. */
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = KIND)
  @JsonSubTypes({
    @JsonSubTypes.Type(value = Shape.Circle.class, name = "CIRCLE"),
    @JsonSubTypes.Type(value = Shape.Label.class, name = "LABEL")
  })
  sealed interface Shape {
    record Circle(double radius, int segments, long id) implements Shape {}

    record Label(String text, boolean bold) implements Shape {}
  }

  /** A union with a value of a kind that cannot be described. */
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = KIND)
  @JsonSubTypes(@JsonSubTypes.Type(value = Group.Members.class, name = "MEMBERS"))
  sealed interface Group {
    record Members(BigDecimal fee) implements Group {}
  }

  /** A union with an implementation that is not a record. */
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = KIND)
  @JsonSubTypes(@JsonSubTypes.Type(value = Plain.class, name = "PLAIN"))
  interface NotRecords {}

  static final class Plain implements NotRecords {}

  @Test
  void valuesOfEveryPlainKindAreDescribed() throws JsonProcessingException {
    JsonNode schemas =
        JSON.readTree(
                OpenApiDocument.complete(GENERATED, List.of(Shape.class), Map.of(), List.of()))
            .get("components")
            .get("schemas");

    assertThat(schemas.get(SHAPE).get("discriminator").get("propertyName").asText())
        .isEqualTo(KIND);
    JsonNode circle = schemas.get("ShapeCircle").get("properties");
    assertThat(circle.get(KIND).get("enum").get(0).asText()).isEqualTo("CIRCLE");
    assertThat(circle.get("radius").get(TYPE).asText()).isEqualTo("number");
    assertThat(circle.get("segments").get("format").asText()).isEqualTo("int32");
    assertThat(circle.get("id").get("format").asText()).isEqualTo("int64");
    JsonNode label = schemas.get("ShapeLabel").get("properties");
    assertThat(label.get("text").get(TYPE).asText()).isEqualTo("string");
    assertThat(label.get("bold").get(TYPE).asText()).isEqualTo("boolean");
  }

  @Test
  void shapesAllowNoOtherValues() throws JsonProcessingException {
    JsonNode schemas =
        JSON.readTree(
                OpenApiDocument.complete(GENERATED, List.of(Shape.class), Map.of(), List.of()))
            .get("components")
            .get("schemas");

    JsonNode circle = schemas.get("ShapeCircle");
    assertThat(circle.get("additionalProperties").isBoolean()).isTrue();
    assertThat(circle.get("additionalProperties").asBoolean()).isFalse();
    // The type value is one of the values, so it is still allowed.
    assertThat(circle.get("properties").has(KIND)).isTrue();
    // The choice between shapes has no values of its own and is left open.
    assertThat(schemas.get(SHAPE).has("additionalProperties")).isFalse();
  }

  @Test
  void unionThatCannotBeDescribedIsRefused() {
    assertThatIllegalArgumentException()
        .isThrownBy(
            () -> OpenApiDocument.complete(GENERATED, List.of(Group.class), Map.of(), List.of()))
        .withMessageContaining("fee")
        .withMessageContaining("java.math.BigDecimal");
    assertThatIllegalArgumentException()
        .isThrownBy(() ->
            OpenApiDocument.complete(GENERATED, List.of(NotRecords.class), Map.of(), List.of()))
        .withMessageContaining("is not a record");
    assertThatIllegalArgumentException()
        .isThrownBy(
            () -> OpenApiDocument.complete(GENERATED, List.of(String.class), Map.of(), List.of()))
        .withMessageContaining("does not say how its type is written");
  }

  @Test
  void exampleIsAddedToItsSchema() throws JsonProcessingException {
    JsonNode example = JSON.readTree("{\"kind\":\"LABEL\",\"text\":\"hello\",\"bold\":true}");

    JsonNode completed =
        JSON.readTree(
            OpenApiDocument.complete(
                GENERATED, List.of(Shape.class), Map.of(SHAPE, example), List.of()));

    assertThat(completed.get("components").get("schemas").get(SHAPE).get("examples"))
        .containsExactly(example);
    JsonNode shapes = completed.get("paths").get("/shapes");
    assertThat(body(shapes, "post").get("example")).isEqualTo(example);
    // A request with another body is left alone.
    assertThat(body(shapes, "put").has("example")).isFalse();
    assertThatIllegalArgumentException()
        .isThrownBy(() ->
            OpenApiDocument.complete(GENERATED, List.of(), Map.of("Missing", example), List.of()))
        .withMessageContaining("Missing");
  }

  private static JsonNode body(JsonNode path, String method) {
    return path.get(method).get("requestBody").get("content").get("application/json");
  }

  @Test
  void descriptionThatCannotBeReadIsRefused() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> OpenApiDocument.complete("not JSON", List.of(), Map.of(), List.of()));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> OpenApiDocument.complete("[]", List.of(), Map.of(), List.of()));
  }
}
