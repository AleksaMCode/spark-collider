package io.github.aleksamcode.collider.server.api;

import io.avaje.http.api.AvajeJavalinPlugin;
import io.avaje.http.api.PathTypeConversion;
import io.github.aleksamcode.collider.server.simulation.SimulationService;
import io.javalin.config.JavalinState;
import io.javalin.http.Context;
import java.util.Objects;
import java.util.UUID;

/**
 * The addresses of the event streams. They are written by hand, unlike the other routes, because
 * the generator of routes has no notion of an answer that never ends.
 */
public final class EventRoutes extends AvajeJavalinPlugin {

  /** The stream about every simulation. */
  public static final String ALL = "/api/events";

  /** The stream about one simulation. */
  public static final String ONE = "/api/simulations/{id}/events";

  private static final String ID = "id";

  private final SimulationService service;
  private final EventStreams streams;

  /** Creates the routes, which open their streams in the given set. */
  public EventRoutes(SimulationService service, EventStreams streams) {
    this.service = Objects.requireNonNull(service, "service");
    this.streams = Objects.requireNonNull(streams, "streams");
  }

  @Override
  public void onStart(JavalinState state) {
    state.routes.sse(ALL, streams::openForAll);
    // Refused before the stream opens, so that the browser gets an ordinary error to read.
    state.routes.before(ONE, this::requireSimulation);
    state.routes.sse(ONE, client -> streams.openFor(id(client.ctx()), client));
  }

  private void requireSimulation(Context context) {
    UUID id = id(context);
    if (service.find(id).isEmpty()) {
      throw new NotFoundException("There is no simulation " + id);
    }
  }

  private static UUID id(Context context) {
    return PathTypeConversion.asUUID(context.pathParam(ID));
  }
}
