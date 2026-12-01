package io.github.aleksamcode.collider.server.api;

import com.fasterxml.jackson.databind.JsonNode;
import io.avaje.http.api.Controller;
import io.avaje.http.api.Get;
import io.avaje.http.api.Produces;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec;
import io.javalin.http.Context;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Serves the OpenAPI description of the API, which is generated from the controllers while
 * compiling and packaged with the server, and completed by {@link OpenApiDocument}. Clients, such
 * as the web interface, generate their code from it, and the page at {@link #PAGE} shows it.
 */
@OpenAPIDefinition(
    info =
        @Info(
            title = "Spark Collider API",
            version = "1",
            description = "Creates, follows, stops and continues simulations."))
@Controller
public final class OpenApiController {

  /** The address the description is served at. */
  public static final String PATH = "/openapi.json";

  /** The address of the page that shows the description and lets requests be tried. */
  public static final String PAGE = "/docs";

  private static final int EXAMPLE_PARTITIONS = 8;
  private static final long EXAMPLE_SEED = 42;
  private static final String EXAMPLE_NAME = "A first try";

  /** Where the generator puts the description on the classpath. */
  static final String RESOURCE = "/meta/openapi.json";

  private final String description;

  /** Reads the packaged description once, and completes it. */
  public OpenApiController() {
    try (InputStream resource = OpenApiController.class.getResourceAsStream(RESOURCE)) {
      if (resource == null) {
        throw new IllegalStateException("The OpenAPI description is missing: " + RESOURCE);
      }
      this.description =
          OpenApiDocument.complete(
              new String(resource.readAllBytes(), StandardCharsets.UTF_8),
              List.of(SimulationSpec.DecaySpec.class, SimulationSpec.SourceSpec.class),
              // The engine's own defaults, so the example is always a request that is accepted.
              Map.of("SimulationSpec", exampleSpec(), "CreateRequest", exampleRequest()),
              List.of(
                  new OpenApiDocument.EventStream(
                      EventRoutes.ALL,
                      "Follow every simulation",
                      "A stream of server-sent events. Sends a 'simulation' event, carrying the"
                          + " simulation, whenever one is created or changes, and a 'removed'"
                          + " event, carrying its id, when one is removed."),
                  new OpenApiDocument.EventStream(
                      EventRoutes.ONE,
                      "Follow a simulation",
                      "A stream of server-sent events. Starts with a 'simulation' event carrying"
                          + " the simulation as it is now. Then sends a 'run' event, carrying the"
                          + " figures of the run, for every run it completes, a 'simulation' event"
                          + " whenever it changes, a 'snapshot' event, carrying its latest"
                          + " snapshot, whenever its beam is saved, and a 'removed' event if it is"
                          + " removed, after which the stream ends.")));
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + RESOURCE, e);
    }
  }

  private static JsonNode exampleSpec() {
    return WebServer.jsonMapper()
        .valueToTree(
            SimulationSpec.from(
                SimulationConfig.builder().seed(EXAMPLE_SEED).build(), EXAMPLE_PARTITIONS));
  }

  private static JsonNode exampleRequest() {
    return WebServer.jsonMapper()
        .valueToTree(
            new CreateRequest(
                EXAMPLE_NAME,
                SimulationSpec.from(
                    SimulationConfig.builder().seed(EXAMPLE_SEED).build(), EXAMPLE_PARTITIONS)));
  }

  /** The OpenAPI description of the API, as JSON. */
  @Hidden
  @Get(PATH)
  @Produces("application/json")
  public String openApi(Context context) {
    // The description changes whenever the server does, so a browser must not keep an old copy:
    // the page that shows it would then describe a server that is no longer running.
    context.header("Cache-Control", "no-cache");
    return description;
  }

  /** The description, as it is served. */
  String description() {
    return description;
  }
}
