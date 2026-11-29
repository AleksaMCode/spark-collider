package io.github.aleksamcode.collider.server;

import io.avaje.inject.BeanScope;
import io.github.aleksamcode.collider.server.api.WebServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Starts the server: {@code make run}. */
public final class ColliderServer {

  private static final Logger LOG = LoggerFactory.getLogger(ColliderServer.class);

  private ColliderServer() {}

  /**
   * Creates everything the server is made of, as {@link ServerBeans} describes, and leaves it
   * running. Stopping the JVM, for example with Ctrl+C, closes it all again in order: simulations
   * that are running pause after their current run and can be continued after the next start.
   */
  // The server lives until the JVM stops; the shutdown hook closes it then.
  @SuppressWarnings("PMD.CloseResource")
  public static void main(String[] args) {
    BeanScope server = BeanScope.builder().shutdownHook(true).build();
    LOG.info("The server is running on port {}", server.get(WebServer.class).port());
  }
}
