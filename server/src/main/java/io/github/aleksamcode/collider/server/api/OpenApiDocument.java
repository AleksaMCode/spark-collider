package io.github.aleksamcode.collider.server.api;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.lang.reflect.RecordComponent;
import java.util.List;
import java.util.Map;

/**
 * Completes the OpenAPI description that is generated while compiling. The generator knows the
 * controllers and the shapes of plain records, but not two things about how this API writes JSON,
 * and code generated from the description, such as the web interface's client, needs both:
 *
 * <ul>
 *   <li>A choice between strategies is one of several shapes, told apart by a {@code type} value.
 *       The generator describes such a choice as an object about which nothing is known. Here it
 *       becomes a {@code oneOf} with a discriminator, with one schema per shape, read from the same
 *       annotations that tell the JSON library how to write it.
 *   <li>The API always writes every value, except the few that may be absent, and expects the same
 *       in requests. The generator marks hardly any value as required. Here every value is marked
 *       required unless its type allows {@code null}.
 * </ul>
 *
 * <p>It also adds examples, so that the page that shows the description offers a request that works
 * instead of one made of zeros.
 */
final class OpenApiDocument {

  private static final ObjectMapper JSON = new ObjectMapper();

  private static final String SCHEMAS = "#/components/schemas/";
  private static final String TYPE = "type";
  private static final String PROPERTIES = "properties";
  private static final String FORMAT = "format";
  private static final String INTEGER = "integer";

  private OpenApiDocument() {}

  /**
   * Completes a generated description.
   *
   * @param generated the description as the generator wrote it
   * @param unions the interfaces whose implementations are told apart by a type value in JSON
   * @param examples an example value for schemas, by the name of the schema. It is added to the
   *     schema, and to every request whose body is that schema, which is where the page looks.
   * @return the completed description, as JSON
   * @throws IllegalArgumentException if the description cannot be read, a union is not written in a
   *     way this can describe, or an example is for a schema that is not there
   */
  static String complete(String generated, List<Class<?>> unions, Map<String, JsonNode> examples) {
    try {
      ObjectNode document = (ObjectNode) JSON.readTree(generated);
      // The generator adds an example address. Without it, the page that shows the description
      // sends requests to wherever the description came from, which is this server.
      document.remove("servers");
      ObjectNode schemas = (ObjectNode) document.path("components").path("schemas");
      unions.forEach(union -> describeUnion(schemas, union));
      schemas.forEach(OpenApiDocument::requireValues);
      examples.forEach((name, example) -> addExample(document, schemas, name, example));
      return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(document);
    } catch (JsonProcessingException | ClassCastException e) {
      throw new IllegalArgumentException("The generated OpenAPI description cannot be read", e);
    }
  }

  /** Replaces the schema of a union by a choice between the schemas of its implementations. */
  private static void describeUnion(ObjectNode schemas, Class<?> union) {
    JsonTypeInfo typeInfo = union.getAnnotation(JsonTypeInfo.class);
    JsonSubTypes subTypes = union.getAnnotation(JsonSubTypes.class);
    if (typeInfo == null || subTypes == null) {
      throw new IllegalArgumentException(union.getName() + " does not say how its type is written");
    }
    String discriminator = typeInfo.property();
    ArrayNode choices = JSON.createArrayNode();
    ObjectNode mapping = JSON.createObjectNode();
    for (JsonSubTypes.Type subType : subTypes.value()) {
      String name = union.getSimpleName() + subType.value().getSimpleName();
      String reference = SCHEMAS + name;
      schemas.set(name, shape(subType, discriminator));
      choices.addObject().put("$ref", reference);
      mapping.put(subType.name(), reference);
    }
    ObjectNode choice = JSON.createObjectNode();
    choice.set("oneOf", choices);
    ObjectNode discriminatedBy = choice.putObject("discriminator");
    discriminatedBy.put("propertyName", discriminator);
    discriminatedBy.set("mapping", mapping);
    schemas.set(union.getSimpleName(), choice);
  }

  /** The schema of one implementation: its type value, and the values of the record. */
  private static ObjectNode shape(JsonSubTypes.Type subType, String discriminator) {
    RecordComponent[] components = subType.value().getRecordComponents();
    if (components == null) {
      throw new IllegalArgumentException(subType.value().getName() + " is not a record");
    }
    ObjectNode shape = JSON.createObjectNode();
    shape.put(TYPE, "object");
    ObjectNode properties = shape.putObject(PROPERTIES);
    ObjectNode type = properties.putObject(discriminator);
    type.put(TYPE, "string");
    type.putArray("enum").add(subType.name());
    for (RecordComponent component : components) {
      properties.set(component.getName(), valueSchema(component));
    }
    return shape;
  }

  private static ObjectNode valueSchema(RecordComponent component) {
    Class<?> type = component.getType();
    ObjectNode schema = JSON.createObjectNode();
    if (type == double.class) {
      schema.put(TYPE, "number");
    } else if (type == int.class) {
      schema.put(TYPE, INTEGER).put(FORMAT, "int32");
    } else if (type == long.class) {
      schema.put(TYPE, INTEGER).put(FORMAT, "int64");
    } else if (type == boolean.class) {
      schema.put(TYPE, "boolean");
    } else if (type == String.class) {
      schema.put(TYPE, "string");
    } else {
      throw new IllegalArgumentException(
          "Cannot describe "
              + component.getName()
              + " of "
              + component.getDeclaringRecord().getName()
              + ": values of type "
              + type.getName()
              + " are not supported in a union");
    }
    return schema;
  }

  private static void addExample(
      ObjectNode document, ObjectNode schemas, String name, JsonNode example) {
    if (!(schemas.get(name) instanceof ObjectNode schema)) {
      throw new IllegalArgumentException("There is no schema " + name + " to give an example for");
    }
    schema.putArray("examples").add(example);
    String reference = SCHEMAS + name;
    for (JsonNode path : document.path("paths")) {
      for (JsonNode operation : path) {
        for (JsonNode body : operation.path("requestBody").path("content")) {
          if (reference.equals(body.path("schema").path("$ref").asText())) {
            ((ObjectNode) body).set("example", example);
          }
        }
      }
    }
  }

  /** Marks every value of a schema as required, unless its type allows null. */
  private static void requireValues(JsonNode schema) {
    JsonNode properties = schema.path(PROPERTIES);
    if (!properties.isObject()) {
      return;
    }
    ArrayNode required = JSON.createArrayNode();
    properties
        .properties()
        .forEach(property -> {
          if (!allowsNull(property.getValue())) {
            required.add(property.getKey());
          }
        });
    ((ObjectNode) schema).set("required", required);
  }

  private static boolean allowsNull(JsonNode property) {
    JsonNode type = property.path(TYPE);
    if (!type.isArray()) {
      return false;
    }
    for (JsonNode allowed : type) {
      if ("null".equals(allowed.asText())) {
        return true;
      }
    }
    return false;
  }
}
