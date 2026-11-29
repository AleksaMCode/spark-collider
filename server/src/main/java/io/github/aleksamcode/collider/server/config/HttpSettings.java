package io.github.aleksamcode.collider.server.config;

import java.net.InetAddress;
import java.util.Objects;

/**
 * Where the server listens for requests.
 *
 * @param host the address to listen on. The default only accepts requests from this machine, which
 *     matters because the API has no sign-in.
 * @param port the port to listen on; 0 picks a free one
 */
public record HttpSettings(String host, int port) {

  private static final int HIGHEST_PORT = 65_535;

  /** Validates the settings. */
  public HttpSettings {
    Objects.requireNonNull(host, "host");
    if (port < 0 || port > HIGHEST_PORT) {
      throw new IllegalArgumentException(
          "port must be between 0 and " + HIGHEST_PORT + " but was " + port);
    }
  }

  /** This machine only, on port 8080. */
  public static HttpSettings defaults() {
    return new HttpSettings(InetAddress.getLoopbackAddress().getHostAddress(), 8080);
  }
}
