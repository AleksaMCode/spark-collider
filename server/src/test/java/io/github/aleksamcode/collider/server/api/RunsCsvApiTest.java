package io.github.aleksamcode.collider.server.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.aleksamcode.collider.engine.DecayMode;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Checks the runs of a simulation as a CSV file: what is in it, and how it is served. */
class RunsCsvApiTest {

  private static final String SIMULATIONS = "/api/simulations/";
  private static final String FILE = "/runs.csv";
  private static final String LINE_END = "\r\n";
  private static final UUID ID = UUID.fromString("0a1b2c3d-0000-4000-8000-000000000001");

  private final ApiFixture api = new ApiFixture();
  private final HttpClient client = HttpClient.newHttpClient();

  @AfterEach
  void stopServer() {
    api.close();
    client.close();
  }

  private HttpResponse<String> get(String path) throws IOException, InterruptedException {
    return client.send(
        HttpRequest.newBuilder(URI.create(api.address() + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private static RunOverview run(int number, List<Long> histogram) {
    return new RunOverview(
        number,
        200,
        1.5 * number,
        12.25,
        300.0,
        0.5,
        histogram,
        DecayMode.IDENTICAL,
        250L,
        Instant.parse("2026-12-01T10:00:00Z").plusSeconds(number));
  }

  @Test
  void fileOfFinishedSimulationHasLineForEveryRunWithWhatTheApiSaysOfIt()
      throws IOException, InterruptedException {
    Simulation created = api.service().create(ApiFixture.SPEC, Optional.of("k1 at 0.9"));
    api.runHandedOver();

    HttpResponse<String> answer = get(SIMULATIONS + created.id() + FILE);

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(answer.headers().firstValue("Content-Type")).contains(RunsCsv.MEDIA_TYPE);
    assertThat(answer.headers().firstValue("Content-Disposition"))
        .contains(
            "attachment; filename=\"k1-at-0-9-"
                + created.id().toString().substring(0, 8)
                + "-runs.csv\"");
    assertThat(answer.headers().firstValue("Cache-Control")).contains("no-store");
    List<String> lines = Arrays.asList(answer.body().split(LINE_END));
    assertThat(answer.body()).endsWith(LINE_END);
    assertThat(lines).hasSize(1 + ApiFixture.RUNS);
    assertThat(lines.getFirst())
        .startsWith(
            "run,mean_charge,mean_energy,max_energy,total_energy,particle_count,decay_mode,"
                + "duration_ms,completed_at,charge_bin_1,charge_bin_2");
    // Every line says of its run what the list of runs says of it, with the numbers in full.
    JsonNode runs =
        WebServer.jsonMapper().readTree(get(SIMULATIONS + created.id() + "/runs").body());
    int columns = lines.getFirst().split(",").length;
    for (int i = 0; i < ApiFixture.RUNS; i++) {
      JsonNode run = runs.get(i);
      String[] values = lines.get(i + 1).split(",", -1);
      assertThat(values).hasSize(columns);
      assertThat(values[0]).isEqualTo(Integer.toString(i + 1));
      assertThat(Double.parseDouble(values[1])).isEqualTo(run.get("meanCharge").asDouble());
      assertThat(Double.parseDouble(values[2])).isEqualTo(run.get("meanEnergy").asDouble());
      assertThat(Double.parseDouble(values[3])).isEqualTo(run.get("maxEnergy").asDouble());
      assertThat(Double.parseDouble(values[4])).isEqualTo(run.get("totalEnergy").asDouble());
      assertThat(values[5]).isEqualTo("200");
      assertThat(values[6]).isEqualTo(run.get("decayMode").asText());
      assertThat(Long.parseLong(values[7])).isEqualTo(run.get("durationMillis").asLong());
      assertThat(Instant.parse(values[8]))
          .isEqualTo(Instant.parse(run.get("completedAt").asText()));
      JsonNode histogram = run.get("chargeHistogram");
      assertThat(values).hasSize(9 + histogram.size());
      for (int bin = 0; bin < histogram.size(); bin++) {
        assertThat(values[9 + bin]).isEqualTo(histogram.get(bin).asText());
      }
    }
  }

  @Test
  void fileOfSimulationThatHasNotRunYetHasOnlyItsColumnNames()
      throws IOException, InterruptedException {
    Simulation waiting = api.service().create(ApiFixture.SPEC);

    HttpResponse<String> answer = get(SIMULATIONS + waiting.id() + FILE);

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(answer.body())
        .isEqualTo(
            "run,mean_charge,mean_energy,max_energy,total_energy,particle_count,decay_mode,"
                + "duration_ms,completed_at"
                + LINE_END);
    assertThat(answer.headers().firstValue("Content-Disposition"))
        .contains(
            "attachment; filename=\"simulation-"
                + waiting.id().toString().substring(0, 8)
                + "-runs.csv\"");
  }

  @Test
  void runThatCompletesWhileTheRunsAreReadIsNotGivenWithoutItsTiming()
      throws IOException, InterruptedException {
    Simulation created = api.service().create(ApiFixture.SPEC);
    // The runs complete between the two things that are read of them: what they reported, and
    // how long they took.
    api.store().afterNextReadOfRuns(api::runHandedOver);

    String[] lines = get(SIMULATIONS + created.id() + FILE).body().split(LINE_END);

    // Whichever runs the file has, it has them whole.
    assertThat(lines)
        .allSatisfy(
            line -> assertThat(line.split(",", -1)).hasSizeGreaterThan(8).doesNotContain(""));
    api.store().afterNextReadOfRuns(() -> {});

    // The same goes for the list of runs.
    Simulation another = api.service().create(ApiFixture.SPEC);
    api.store().afterNextReadOfRuns(api::runHandedOver);

    JsonNode runs =
        WebServer.jsonMapper().readTree(get(SIMULATIONS + another.id() + "/runs").body());

    assertThat(runs)
        .allSatisfy(run -> {
          assertThat(run.path("durationMillis").isIntegralNumber()).as("%s", run).isTrue();
          assertThat(run.path("completedAt").isTextual()).as("%s", run).isTrue();
        });
  }

  @Test
  void fileOfUnknownSimulationIsRefusedAsEverythingElseOfItIs()
      throws IOException, InterruptedException {
    HttpResponse<String> unknown = get(SIMULATIONS + UUID.randomUUID() + FILE);

    assertThat(unknown.statusCode()).isEqualTo(404);
    assertThat(unknown.headers().firstValue("Content-Type")).contains("application/json");
    assertThat(unknown.headers().firstValue("Content-Disposition")).isEmpty();
    assertThat(WebServer.jsonMapper().readTree(unknown.body()).get("status").asInt())
        .isEqualTo(404);
    assertThat(get(SIMULATIONS + "no-id" + FILE).statusCode()).isEqualTo(400);
  }

  @Test
  void runsAreWrittenInFullAndWhatWasNotMeasuredIsLeftEmpty() {
    RunOverview unmeasured =
        new RunOverview(
            1, 200, 1.0E-7, 12.25, 1.0E12, 1.0 / 3, List.of(1L, 2L), DecayMode.MIXED, null, null);

    String csv = RunsCsv.of(List.of(unmeasured, run(2, List.of(3L, 4L, 5L))));

    // As many columns as the run with the most bins needs, and nothing where a run has none.
    assertThat(csv.split(LINE_END))
        .containsExactly(
            "run,mean_charge,mean_energy,max_energy,total_energy,particle_count,decay_mode,"
                + "duration_ms,completed_at,charge_bin_1,charge_bin_2,charge_bin_3",
            "1,0.3333333333333333,1.0E-7,12.25,1.0E12,200,MIXED,,,1,2,",
            "2,0.5,3.0,12.25,300.0,200,IDENTICAL,250,2026-12-01T10:00:02Z,3,4,5");
  }

  @Test
  void fileIsCalledByTheNameOfTheSimulationInWhatEveryFileSystemTakes() {
    assertThat(RunsCsv.fileName(ID, Optional.of("  K1 at 0.9 / Čačak \"run\"  ")))
        .isEqualTo("k1-at-0-9-a-ak-run-0a1b2c3d-runs.csv");
    assertThat(RunsCsv.fileName(ID, Optional.empty())).isEqualTo("simulation-0a1b2c3d-runs.csv");
    // Nothing of the name is left: it is called as one without a name.
    assertThat(RunsCsv.fileName(ID, Optional.of("čćž / \\ ..")))
        .isEqualTo("simulation-0a1b2c3d-runs.csv");
    // A long name is cut, and not at a hyphen.
    assertThat(RunsCsv.fileName(ID, Optional.of("ab ".repeat(33))))
        .isEqualTo("ab-".repeat(19) + "ab-0a1b2c3d-runs.csv")
        .doesNotContain("--");
  }
}
