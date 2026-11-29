package io.github.aleksamcode.collider.server.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.avaje.http.api.AvajeJavalinPlugin;
import io.github.aleksamcode.collider.server.config.HttpSettings;
import io.javalin.Javalin;
import io.javalin.json.JavalinJackson;
import io.javalin.openapi.plugin.swagger.SwaggerPlugin;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The web server the API is served from. It is given its routes, which are generated from the
 * controllers. Of its own it adds only how JSON is written, and the Swagger page that shows the
 * description of the API.
 */
public final class WebServer implements AutoCloseable {

  private static final Logger LOG = LoggerFactory.getLogger(WebServer.class);

  private final HttpSettings settings;
  private final Javalin javalin;

  /**
   * Prepares the server; {@link #start()} makes it listen.
   *
   * @param settings where to listen
   * @param routes the routes to serve
   */
  public WebServer(HttpSettings settings, List<? extends AvajeJavalinPlugin> routes) {
    this.settings = Objects.requireNonNull(settings, "settings");
    List<AvajeJavalinPlugin> served = List.copyOf(routes);
    this.javalin =
        Javalin.create(config -> {
          config.startup.showJavalinBanner = false;
          config.jsonMapper(new JavalinJackson(jsonMapper(), false));
          served.forEach(config::registerPlugin);
          // The page that shows the description of the API and lets requests be tried.
          config.registerPlugin(
              new SwaggerPlugin(swagger ->
                  swagger
                      .withDocumentationPath(OpenApiController.PATH)
                      .withUiPath(OpenApiController.PAGE)
                      .withTitle("Spark Collider API")
                      // Keeps the page from sending the description to an online checker.
                      .withValidatorUrl("none")));
        });
  }

  /**
   * How the API writes JSON: times as text such as {@code 2026-11-29T10:00:00Z}, and values that
   * are absent left out.
   */
  public static ObjectMapper jsonMapper() {
    return new ObjectMapper()
        .registerModule(new JavaTimeModule())
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        .setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL);
  }

  /** Starts listening for requests. */
  public void start() {
    javalin.start(settings.host(), settings.port());
    LOG.info("Listening on http://{}:{}", settings.host(), port());
  }

  /** The port the server listens on, which was chosen at start if the settings said 0. */
  public int port() {
    return javalin.port();
  }

  /** Stops listening. Requests being answered are given a moment to finish. */
  @Override
  public void close() {
    javalin.stop();
  }
}
