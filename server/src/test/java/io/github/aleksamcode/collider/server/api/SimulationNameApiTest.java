package io.github.aleksamcode.collider.server.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Checks what a simulation is called: when it is created, and when that is changed later. */
class SimulationNameApiTest {

  private static final String SIMULATIONS = "/api/simulations";
  private static final String SPEC = "spec";
  private static final String NAME = "name";
  private static final String STATUS = "status";

  private static final ObjectMapper JSON = WebServer.jsonMapper();

  private final ApiFixture api = new ApiFixture();
  private final HttpClient client = HttpClient.newHttpClient();

  /** An answer of the API: its status code and its body as JSON. */
  private record Answer(int status, JsonNode body) {}

  @AfterEach
  void stopServer() {
    api.close();
    client.close();
  }

  private Answer send(HttpRequest.Builder request) throws IOException, InterruptedException {
    HttpResponse<String> response =
        client.send(
            request.header("Content-Type", "application/json").build(),
            HttpResponse.BodyHandlers.ofString());
    return new Answer(response.statusCode(), JSON.readTree(response.body()));
  }

  private HttpRequest.Builder to(String path) {
    return HttpRequest.newBuilder(URI.create(api.address() + path));
  }

  private Answer get(String path) throws IOException, InterruptedException {
    return send(to(path).GET());
  }

  private Answer post(String body) throws IOException, InterruptedException {
    return send(to(SIMULATIONS).POST(HttpRequest.BodyPublishers.ofString(body)));
  }

  private Answer put(String path, String body) throws IOException, InterruptedException {
    return send(to(path).PUT(HttpRequest.BodyPublishers.ofString(body)));
  }

  private static String one(String id) {
    return SIMULATIONS + "/" + id;
  }

  /** Where a simulation is called something else. */
  private static String nameOf(String id) {
    return one(id) + "/name";
  }

  /** A request to create a simulation with valid settings, called as given. */
  private static String askedAs(String name) {
    ObjectNode request = JSON.createObjectNode();
    request.put(NAME, name);
    request.set(SPEC, JSON.valueToTree(ApiFixture.SPEC));
    return request.toString();
  }

  private String create() throws IOException, InterruptedException {
    Answer created = post(JSON.writeValueAsString(new CreateRequest(null, ApiFixture.SPEC)));
    assertThat(created.status()).isEqualTo(201);
    return created.body().get("id").asText();
  }

  private static List<String> problems(Answer answer) {
    List<String> fields = new ArrayList<>();
    answer.body().get("problems").forEach(problem -> fields.add(problem.get("field").asText()));
    return fields;
  }

  private static void assertRefused(Answer answer, int status) {
    assertThat(answer.status()).as("%s", answer.body()).isEqualTo(status);
    assertThat(answer.body().get(STATUS).asInt()).isEqualTo(status);
    assertThat(answer.body().get("message").asText()).isNotBlank();
  }

  @Test
  void simulationIsCreatedWithTheNameItIsGiven() throws IOException, InterruptedException {
    Answer named = post(askedAs("  k1 at 0.9  "));
    Answer blank = post(askedAs("   "));

    assertThat(named.status()).isEqualTo(201);
    // Without the spaces around it.
    assertThat(named.body().get(NAME).asText()).isEqualTo("k1 at 0.9");
    assertThat(get(one(named.body().get("id").asText())).body().get(NAME).asText())
        .isEqualTo("k1 at 0.9");
    // A name of nothing but spaces is no name.
    assertThat(blank.status()).isEqualTo(201);
    assertThat(blank.body().has(NAME)).isFalse();
  }

  @Test
  void requestWithoutSettingsOrWithNameThatIsTooLongIsRefused()
      throws IOException, InterruptedException {
    Answer noSettings = post("{\"name\": \"No settings\"}");
    assertRefused(noSettings, 400);
    assertThat(problems(noSettings)).containsExactly(SPEC);

    // The settings by themselves, as a request was before it could carry a name.
    assertRefused(post(JSON.writeValueAsString(ApiFixture.SPEC)), 400);

    Answer longName = post(askedAs("n".repeat(101)));
    assertRefused(longName, 400);
    assertThat(problems(longName)).containsExactly(NAME);
    assertThat(post(askedAs("n".repeat(100))).status()).isEqualTo(201);
  }

  @Test
  void simulationIsCalledSomethingElseOrNothing() throws IOException, InterruptedException {
    String id = create();
    String name = nameOf(id);

    Answer named = put(name, "{\"name\": \" First try \"}");
    Answer renamed = put(name, "{\"name\": \"Second try\"}");

    assertThat(named.status()).isEqualTo(200);
    assertThat(named.body().get(NAME).asText()).isEqualTo("First try");
    assertThat(renamed.body().get(NAME).asText()).isEqualTo("Second try");
    assertThat(get(one(id)).body().get(NAME).asText()).isEqualTo("Second try");
    // The rest of it is as it was.
    assertThat(renamed.body().get(STATUS).asText()).isEqualTo("QUEUED");
    assertThat(renamed.body().get(SPEC)).hasToString(JSON.valueToTree(ApiFixture.SPEC).toString());

    // Without a name, or with null or nothing but spaces for one, it has none afterwards.
    for (String none : List.of("{}", "{\"name\": null}", "{\"name\": \"  \"}")) {
      put(name, "{\"name\": \"Again\"}");
      Answer unnamed = put(name, none);
      assertThat(unnamed.status()).as(none).isEqualTo(200);
      assertThat(unnamed.body().has(NAME)).as(none).isFalse();
    }
  }

  @Test
  void nameThatCannotBeGivenIsRefused() throws IOException, InterruptedException {
    String id = create();
    String unknown = nameOf(UUID.randomUUID().toString());

    assertRefused(put(nameOf(id), "{\"name\": \"" + "n".repeat(101) + "\"}"), 400);
    assertRefused(put(nameOf(id), "{\"name\": 7, \"colour\": 1}"), 400);
    assertRefused(put(unknown, "{\"name\": \"Nobody\"}"), 404);
    assertThat(get(one(id)).body().has(NAME)).isFalse();
  }
}
