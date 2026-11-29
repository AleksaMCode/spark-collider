package io.github.aleksamcode.collider.server.config;

import io.smallrye.config.SmallRyeConfigBuilder;
import java.util.Locale;
import java.util.Optional;
import org.eclipse.microprofile.config.Config;

/**
 * The settings of the server.
 *
 * <p>Each setting has a name such as {@code db.url}. Its value is taken from the first of these
 * that has one: a Java system property of that name, an environment variable ({@code DB_URL}), a
 * {@code .env} file in the working directory, and the defaults packaged with the server. Secrets
 * have no default, so they can only come from outside the code.
 *
 * @param database how to reach the database
 */
public record ServerConfig(DatabaseSettings database) {

  /** Loads the settings from the environment the server is running in. */
  public static ServerConfig load() {
    return from(new SmallRyeConfigBuilder().addDefaultSources().addDiscoveredSources().build());
  }

  /**
   * Reads the settings from a configuration.
   *
   * @throws IllegalStateException if a required setting is missing
   */
  public static ServerConfig from(Config config) {
    return new ServerConfig(
        new DatabaseSettings(
            required(config, "db.url"),
            required(config, "db.user"),
            required(config, "db.password")));
  }

  private static String required(Config config, String name) {
    Optional<String> value = config.getOptionalValue(name, String.class);
    return value.orElseThrow(() ->
        new IllegalStateException(
            "Missing required setting "
                + name
                + ". Set the environment variable "
                + name.toUpperCase(Locale.ROOT).replace('.', '_')
                + ", for example in a .env file (see .env.example)."));
  }
}
