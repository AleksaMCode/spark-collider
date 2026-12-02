package io.github.aleksamcode.collider.server.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Checks the list of simulations: its pages, and its statuses. */
class SimulationListApiTest {

  private static final String SIMULATIONS = "/api/simulations";
  private static final String ITEMS = "items";
  private static final String PAGE = "page";
  private static final String SIZE = "size";
  private static final String TOTAL = "total";
  private static final String PAGES = "pages";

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

  private Answer get(String path) throws IOException, InterruptedException {
    return send(HttpRequest.newBuilder(URI.create(api.address() + path)).GET());
  }

  private Answer post(String path, String body) throws IOException, InterruptedException {
    return send(
        HttpRequest.newBuilder(URI.create(api.address() + path))
            .POST(HttpRequest.BodyPublishers.ofString(body)));
  }

  private String create() throws IOException, InterruptedException {
    Answer created =
        post(SIMULATIONS, JSON.writeValueAsString(new CreateRequest(null, ApiFixture.SPEC)));
    assertThat(created.status()).isEqualTo(201);
    return created.body().get("id").asText();
  }

  private String createAndRun() throws IOException, InterruptedException {
    String id = create();
    api.runHandedOver();
    return id;
  }

  private static List<String> ids(Answer page) {
    List<String> ids = new ArrayList<>();
    page.body().get(ITEMS).forEach(simulation -> ids.add(simulation.get("id").asText()));
    return ids;
  }

  @Test
  void simulationsAreListedNewestFirst() throws IOException, InterruptedException {
    Answer none = get(SIMULATIONS);
    assertThat(none.body().get(ITEMS)).isEmpty();
    assertThat(none.body().get(TOTAL).asInt()).isZero();
    assertThat(none.body().get(PAGES).asInt()).isZero();
    String first = create();
    Thread.sleep(5);
    String second = create();

    Answer listed = get(SIMULATIONS);

    assertThat(ids(listed)).containsExactly(second, first);
    assertThat(listed.status()).isEqualTo(200);
    // Without being asked otherwise: the first page, of 20.
    assertThat(listed.body().get(PAGE).asInt()).isEqualTo(1);
    assertThat(listed.body().get(SIZE).asInt()).isEqualTo(20);
    assertThat(listed.body().get(TOTAL).asInt()).isEqualTo(2);
    assertThat(listed.body().get(PAGES).asInt()).isEqualTo(1);
  }

  @Test
  void simulationsAreListedPageByPage() throws IOException, InterruptedException {
    List<String> created = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      created.add(create());
      Thread.sleep(5);
    }
    List<String> newestFirst = created.reversed();

    Answer first = get(SIMULATIONS + "?page=1&size=2");
    Answer last = get(SIMULATIONS + "?page=3&size=2");
    Answer afterTheLast = get(SIMULATIONS + "?page=4&size=2");

    assertThat(ids(first)).containsExactlyElementsOf(newestFirst.subList(0, 2));
    assertThat(ids(last)).containsExactly(newestFirst.get(4));
    assertThat(ids(afterTheLast)).isEmpty();
    for (Answer page : List.of(first, last, afterTheLast)) {
      assertThat(page.status()).isEqualTo(200);
      assertThat(page.body().get(SIZE).asInt()).isEqualTo(2);
      assertThat(page.body().get(TOTAL).asInt()).isEqualTo(5);
      assertThat(page.body().get(PAGES).asInt()).isEqualTo(3);
    }
    assertThat(last.body().get(PAGE).asInt()).isEqualTo(3);
  }

  @Test
  void simulationsAreListedByStatus() throws IOException, InterruptedException {
    String finished = createAndRun();
    String stopped = create();
    post(SIMULATIONS + "/" + stopped + "/stop", "");
    String waiting = create();

    Answer one = get(SIMULATIONS + "?status=FINISHED");
    Answer two = get(SIMULATIONS + "?status=QUEUED&status=STOPPED");
    Answer none = get(SIMULATIONS + "?status=FAILED");

    assertThat(ids(one)).containsExactly(finished);
    assertThat(one.body().get(TOTAL).asInt()).isEqualTo(1);
    assertThat(ids(two)).containsExactlyInAnyOrder(waiting, stopped);
    assertThat(two.body().get(TOTAL).asInt()).isEqualTo(2);
    assertThat(ids(none)).isEmpty();
    assertThat(none.body().get(TOTAL).asInt()).isZero();
  }

  @Test
  void pageOrSizeOutsideItsRangeIsBadRequest() throws IOException, InterruptedException {
    assertThat(get(SIMULATIONS + "?page=0").status()).isEqualTo(400);
    assertThat(get(SIMULATIONS + "?size=0").status()).isEqualTo(400);
    assertThat(get(SIMULATIONS + "?size=101").status()).isEqualTo(400);
    assertThat(get(SIMULATIONS + "?page=first").status()).isEqualTo(400);
    assertThat(get(SIMULATIONS + "?status=SLEEPING").status()).isEqualTo(400);
    assertThat(get(SIMULATIONS + "?size=100").status()).isEqualTo(200);
  }
}
