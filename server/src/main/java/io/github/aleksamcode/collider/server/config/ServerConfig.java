package io.github.aleksamcode.collider.server.config;

import io.smallrye.config.SmallRyeConfigBuilder;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.eclipse.microprofile.config.Config;

/**
 * The settings of the server.
 *
 * <p>Each setting has a name such as {@code db.url}. Its value is taken from the first of these
 * that has one: a Java system property of that name, an environment variable ({@code DB_URL}), and
 * a {@code .env} file in the working directory. Settings that say how the server behaves have a
 * default. Addresses and secrets have none, so they can only come from outside the code.
 *
 * @param http where the server listens for requests
 * @param database how to reach the database
 * @param storage where beam snapshots are kept
 * @param spark where simulations run
 * @param simulations how simulations are run
 */
public record ServerConfig(
    HttpSettings http,
    DatabaseSettings database,
    StorageSettings storage,
    SparkSettings spark,
    SimulationSettings simulations) {

  /** Validates the settings. */
  public ServerConfig {
    Objects.requireNonNull(http, "http");
    Objects.requireNonNull(database, "database");
    Objects.requireNonNull(storage, "storage");
    Objects.requireNonNull(spark, "spark");
    Objects.requireNonNull(simulations, "simulations");
  }

  /** Loads the settings from the environment the server is running in. */
  public static ServerConfig load() {
    return from(source());
  }

  /** Loads only the database settings, for tools that need nothing else. */
  public static DatabaseSettings loadDatabase() {
    return database(source());
  }

  /**
   * Reads the settings from a configuration.
   *
   * @throws IllegalStateException if a required setting is missing
   * @throws IllegalArgumentException if a setting has a value that is not allowed
   */
  public static ServerConfig from(Config config) {
    SimulationSettings defaults = SimulationSettings.defaults();
    HttpSettings http = HttpSettings.defaults();
    return new ServerConfig(
        new HttpSettings(
            config.getOptionalValue("server.host", String.class).orElse(http.host()),
            number(config, "server.port", http.port())),
        database(config),
        new StorageSettings(
            required(config, "s3.bucket"),
            config.getOptionalValue("s3.endpoint", String.class),
            config
                .getOptionalValue("s3.region", String.class)
                .orElse(StorageSettings.DEFAULT_REGION),
            required(config, "s3.access.key"),
            required(config, "s3.secret.key")),
        new SparkSettings(
            config
                .getOptionalValue("spark.master", String.class)
                .orElse(SparkSettings.defaults().master())),
        new SimulationSettings(
            number(config, "simulation.max.concurrent", defaults.maxConcurrent()),
            number(config, "simulation.snapshot.every.runs", defaults.snapshotEveryRuns()),
            number(config, "simulation.sample.size", defaults.sampleSize())));
  }

  private static Config source() {
    return new SmallRyeConfigBuilder().addDefaultSources().addDiscoveredSources().build();
  }

  private static DatabaseSettings database(Config config) {
    return new DatabaseSettings(
        required(config, "db.url"), required(config, "db.user"), required(config, "db.password"));
  }

  private static int number(Config config, String name, int defaultValue) {
    return config.getOptionalValue(name, Integer.class).orElse(defaultValue);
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
