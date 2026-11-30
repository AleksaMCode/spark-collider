package io.github.aleksamcode.collider.server.persistence;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.aleksamcode.collider.server.config.DatabaseSettings;
import io.github.aleksamcode.collider.server.simulation.RunSummaryRepository;
import io.github.aleksamcode.collider.server.simulation.SimulationRepository;
import io.github.aleksamcode.collider.server.simulation.SnapshotRepository;
import org.flywaydb.core.Flyway;
import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;

/**
 * The connection to the database: a pool of connections, with the schema brought up to date.
 *
 * <p>Opening it applies every migration that has not been applied yet, so the tables always match
 * the code that is running.
 */
public final class Database implements AutoCloseable {

  private final HikariDataSource dataSource;
  private final DSLContext dsl;

  /** Connects to the database and brings its schema up to date. */
  // The pool is closed here only if migrating fails. Otherwise it stays open for the lifetime of
  // this object, which try-with-resources could not express.
  @SuppressWarnings("PMD.UseTryWithResources")
  public Database(DatabaseSettings settings) {
    HikariConfig pool = new HikariConfig();
    pool.setJdbcUrl(settings.url());
    pool.setUsername(settings.user());
    pool.setPassword(settings.password());
    pool.setPoolName("collider");
    this.dataSource = new HikariDataSource(pool);
    boolean migrated = false;
    try {
      Flyway.configure().dataSource(dataSource).load().migrate();
      migrated = true;
    } finally {
      if (!migrated) {
        dataSource.close();
      }
    }
    this.dsl = DSL.using(dataSource, SQLDialect.POSTGRES);
  }

  /** The entry point for running queries. Each query borrows a connection from the pool. */
  public DSLContext dsl() {
    return dsl;
  }

  /** The simulations kept in this database. */
  public SimulationRepository simulations() {
    return new JooqSimulationRepository(dsl);
  }

  /** The run summaries kept in this database. */
  public RunSummaryRepository runSummaries() {
    return new JooqRunSummaryRepository(dsl);
  }

  /** The snapshot records kept in this database. */
  public SnapshotRepository snapshots() {
    return new JooqSnapshotRepository(dsl);
  }

  /** Closes the connection pool. */
  @Override
  public void close() {
    dataSource.close();
  }
}
