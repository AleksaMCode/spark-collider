package io.github.aleksamcode.collider.server.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.config.HttpSettings;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Checks the OpenAPI description the server gives out, and the page that shows it. */
class ApiDescriptionTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String SCHEMA_PREFIX = "#/components/schemas/";
  private static final String JSON_TYPE = "application/json";
  private static final String CONTENT = "content";
  private static final String REQUIRED = "required";
  private static final String PROPERTIES = "properties";
  private static final String ONE_OF = "oneOf";
  private static final String TYPE = "type";
  private static final String FLUCTUATION_RATE = "fluctuationRate";

  private final OpenApiController controller = new OpenApiController();

  private JsonNode description() throws JsonProcessingException {
    return JSON.readTree(controller.description());
  }

  private JsonNode schemas() throws JsonProcessingException {
    return description().get("components").get("schemas");
  }

  /** The texts in a JSON list. */
  private static List<String> names(JsonNode list) {
    List<String> names = new ArrayList<>();
    list.forEach(name -> names.add(name.asText()));
    return names;
  }

  @Test
  void everyOperationIsDescribedButNotTheDescriptionItself() throws JsonProcessingException {
    JsonNode description = description();

    assertThat(description.get("info").get("title").asText()).isEqualTo("Spark Collider API");
    assertThat(description.get("paths").properties())
        .extracting(path -> path.getKey())
        .containsExactlyInAnyOrder(
            "/api/simulations",
            "/api/simulations/{id}",
            "/api/simulations/{id}/name",
            "/api/simulations/{id}/stop",
            "/api/simulations/{id}/resume",
            "/api/simulations/{id}/runs",
            "/api/simulations/{id}/runs.csv",
            "/api/simulations/{id}/runs/{run}",
            "/api/simulations/{id}/snapshot",
            EventRoutes.ONE,
            EventRoutes.ALL);
    // Requests tried from the page go to the server the description came from.
    assertThat(description.has("servers")).isFalse();
  }

  @Test
  void eventStreamsAreDescribedThoughTheyAreNotControllers() throws JsonProcessingException {
    JsonNode paths = description().get("paths");

    JsonNode all = paths.get(EventRoutes.ALL).get("get");
    assertThat(all.get("summary").asText()).isEqualTo("Follow every simulation");
    assertThat(all.get("responses").get("200").get(CONTENT).has("text/event-stream")).isTrue();
    assertThat(all.has("parameters")).isFalse();
    assertThat(all.get("responses").has("404")).isFalse();

    JsonNode one = paths.get(EventRoutes.ONE).get("get");
    assertThat(one.get("description").asText())
        .contains("'run'", "'simulation'", "'snapshot'", "'removed'");
    assertThat(one.get("parameters")).hasSize(1);
    assertThat(one.get("parameters").get(0).get("name").asText()).isEqualTo("id");
    assertThat(one.get("responses").get("404").get(CONTENT).get(JSON_TYPE).get("schema"))
        .hasToString("{\"$ref\":\"#/components/schemas/ApiError\"}");
  }

  @Test
  void errorIsDescribedAsJsonWhateverTheOperationAnswersWith() throws JsonProcessingException {
    JsonNode file = description().at("/paths/~1api~1simulations~1{id}~1runs.csv/get/responses");

    // The file is CSV. An error is not: it is what every other operation answers with, as JSON.
    assertThat(file.at("/200/content").properties())
        .extracting(java.util.Map.Entry::getKey)
        .containsExactly("text/csv; charset=utf-8");
    assertThat(file.at("/404/content").properties())
        .extracting(java.util.Map.Entry::getKey)
        .containsExactly(JSON_TYPE);
    // And so for every answer that is an error, of every operation.
    List<String> typesOfErrors = new ArrayList<>();
    for (JsonNode carried : description().findValues(CONTENT)) {
      carried.properties().stream()
          .filter(
              of -> (SCHEMA_PREFIX + "ApiError").equals(of.getValue().at("/schema/$ref").asText()))
          .forEach(of -> typesOfErrors.add(of.getKey()));
    }
    assertThat(typesOfErrors).hasSizeGreaterThan(10).containsOnly(JSON_TYPE);
  }

  @Test
  void valuesThatAreAlwaysThereAreRequired() throws JsonProcessingException {
    JsonNode schemas = schemas();

    assertThat(names(schemas.get("SimulationSpec").get(REQUIRED)))
        .containsExactly(
            "beamSize",
            "numberOfSeeds",
            "runs",
            "crossingsPerRun",
            "decay",
            "scaling",
            "source",
            "selection",
            "seed",
            "partitions");
    // Values that may be absent are the only ones not required.
    assertThat(names(schemas.get("SimulationView").get(REQUIRED)))
        .contains("id", "status", "spec")
        .doesNotContain("error");
    assertThat(names(schemas.get("ResumeRequest").get(REQUIRED))).isEmpty();
    // All there is of a snapshot: where the beam was saved is not told.
    assertThat(names(schemas.get("SnapshotView").get(REQUIRED)))
        .containsExactly("run", "particleCount", "savedAt");
    assertThat(schemas.get("SnapshotView").get("properties").has("location")).isFalse();
    assertThat(schemas.has("SnapshotRecord")).isFalse();
    assertThat(names(schemas.get("Particle").get(REQUIRED))).containsExactly("energy", "charge");
  }

  @Test
  void exampleRequestIsOneTheServerAccepts() throws JsonProcessingException {
    JsonNode example =
        description()
            .get("paths")
            .get("/api/simulations")
            .get("post")
            .get("requestBody")
            .get(CONTENT)
            .get(JSON_TYPE)
            .get("example");

    CreateRequest request = WebServer.jsonMapper().treeToValue(example, CreateRequest.class);

    assertThat(request.name()).isEqualTo("A first try");
    assertThat(request.spec().toConfig()).isEqualTo(SimulationConfig.builder().seed(42).build());
    assertThat(example.get("spec").get("decay").get(TYPE).asText()).isEqualTo("MIXED");
    new RequestValidator().validate(request, null);
  }

  @Test
  void kindsOfDecayAreToldApartByTheirType() throws JsonProcessingException {
    JsonNode schemas = schemas();

    JsonNode decay = schemas.get("DecaySpec");
    assertThat(decay.get(ONE_OF))
        .extracting(choice -> choice.get("$ref").asText())
        .containsExactly(
            SCHEMA_PREFIX + "DecaySpecIdentical",
            SCHEMA_PREFIX + "DecaySpecFluctuation",
            SCHEMA_PREFIX + "DecaySpecPairProduction",
            SCHEMA_PREFIX + "DecaySpecMixed");
    assertThat(decay.get("discriminator").get("propertyName").asText()).isEqualTo(TYPE);
    assertThat(decay.get("discriminator").get("mapping").get("PAIR_PRODUCTION").asText())
        .isEqualTo(SCHEMA_PREFIX + "DecaySpecPairProduction");

    JsonNode fluctuation = schemas.get("DecaySpecFluctuation");
    assertThat(names(fluctuation.get(REQUIRED))).containsExactly(TYPE, FLUCTUATION_RATE);
    assertThat(names(fluctuation.get(PROPERTIES).get(TYPE).get("enum")))
        .containsExactly("FLUCTUATION");
    assertThat(fluctuation.get(PROPERTIES).get(FLUCTUATION_RATE).get(TYPE).asText())
        .isEqualTo("number");
    assertThat(names(schemas.get("DecaySpecIdentical").get(REQUIRED))).containsExactly(TYPE);
  }

  @Test
  void kindsOfSourceAreToldApartByTheirType() throws JsonProcessingException {
    JsonNode schemas = schemas();

    assertThat(schemas.get("SourceSpec").get(ONE_OF)).hasSize(2);
    assertThat(names(schemas.get("SourceSpecFixed").get(REQUIRED)))
        .containsExactly(TYPE, "energy", "charge");
    assertThat(names(schemas.get("SourceSpecRanged").get(REQUIRED)))
        .containsExactly(TYPE, "minEnergy", "maxEnergy", "minCharge", "maxCharge");
  }

  @Test
  void nothingIsLeftUndescribed() throws JsonProcessingException {
    // An object without values, a choice or a list of names is one the generator knew nothing
    // about: a new union that has to be handed to the completion of the description.
    schemas()
        .properties()
        .forEach(schema ->
            assertThat(
                    schema.getValue().has(PROPERTIES)
                        || schema.getValue().has(ONE_OF)
                        || schema.getValue().has("enum"))
                .as(schema.getKey())
                .isTrue());
  }

  // How addresses of each kind are written is what is being tested, so they are spelled out.
  @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
  @Test
  void addressOfTheServerIsWrittenSoThatItCanBeUsed() {
    assertThat(WebServer.address("127.0.0.1", 8080)).isEqualTo("http://127.0.0.1:8080");
    assertThat(WebServer.address("localhost", 80)).isEqualTo("http://localhost:80");
    // An IPv6 host goes in brackets, or its colons could not be told from the one of the port.
    assertThat(WebServer.address("::1", 8080)).isEqualTo("http://[::1]:8080");
    assertThat(WebServer.address("0:0:0:0:0:0:0:1", 12_345))
        .isEqualTo("http://[0:0:0:0:0:0:0:1]:12345");
    assertThat(URI.create(WebServer.address("0:0:0:0:0:0:0:1", 12_345)).getPort())
        .isEqualTo(12_345);
    assertThatIllegalArgumentException().isThrownBy(() -> WebServer.address("not a host", 80));
  }

  @Test
  void pageThatShowsTheDescriptionIsServed() throws IOException, InterruptedException {
    String loopback = InetAddress.getLoopbackAddress().getHostAddress();
    try (WebServer server =
            new WebServer(
                new HttpSettings(loopback, 0), List.of(new OpenApiController$Route(controller)));
        HttpClient client = HttpClient.newHttpClient()) {
      server.start();
      String address = server.address();

      HttpResponse<String> page =
          client.send(
              HttpRequest.newBuilder(URI.create(address + OpenApiController.PAGE)).build(),
              HttpResponse.BodyHandlers.ofString());
      HttpResponse<String> served =
          client.send(
              HttpRequest.newBuilder(URI.create(address + OpenApiController.PATH)).build(),
              HttpResponse.BodyHandlers.ofString());

      assertThat(page.statusCode()).isEqualTo(200);
      assertThat(page.headers().firstValue("Content-Type").orElse("")).contains("text/html");
      assertThat(page.body()).contains("swagger-ui", OpenApiController.PATH, "Spark Collider API");
      assertThat(served.statusCode()).isEqualTo(200);
      assertThat(served.headers().firstValue("Cache-Control")).contains("no-cache");
      assertThat(served.body()).isEqualTo(controller.description());
    }
  }
}
