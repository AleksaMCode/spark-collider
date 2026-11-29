package io.github.aleksamcode.collider.server.persistence;

import io.github.aleksamcode.collider.server.config.DatabaseSettings;
import io.github.aleksamcode.collider.server.config.ServerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Brings the schema of the database up to date without starting the server, for {@code make
 * migrate}. The server does the same whenever it starts, so this is only needed to prepare or
 * inspect a database ahead of that.
 */
public final class MigrateDatabase {

  private static final Logger LOG = LoggerFactory.getLogger(MigrateDatabase.class);

  private MigrateDatabase() {}

  /** Applies the migrations that the database in the settings has not had yet. */
  public static void main(String[] args) {
    DatabaseSettings settings = ServerConfig.loadDatabase();
    LOG.info("Migrating {}", settings.urlWithoutSecrets());
    // Opening the database applies the migrations; there is nothing else to do with it.
    try (Database _ = new Database(settings)) {
      LOG.info("The database is up to date");
    }
  }
}
