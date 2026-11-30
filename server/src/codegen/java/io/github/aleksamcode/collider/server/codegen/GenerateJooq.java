package io.github.aleksamcode.collider.server.codegen;

import org.flywaydb.core.Flyway;
import org.jooq.codegen.GenerationTool;
import org.jooq.meta.jaxb.Configuration;
import org.jooq.meta.jaxb.Database;
import org.jooq.meta.jaxb.Generator;
import org.jooq.meta.jaxb.Jdbc;
import org.jooq.meta.jaxb.Target;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * Regenerates the jOOQ classes for the database schema.
 *
 * <p>It starts a PostgreSQL container that exists only for this run, applies the migrations to it
 * and lets jOOQ describe the resulting schema as Java classes. The classes are committed, so an
 * ordinary build needs neither a database nor Docker.
 *
 * <p>Arguments: the PostgreSQL image, the folder of the migrations, and the folder to write to.
 */
public final class GenerateJooq {

  private static final String DATABASE = "collider";
  private static final String USER = "codegen";
  private static final String PASSWORD = "codegen";
  private static final int PORT = 5432;

  private GenerateJooq() {}

  /** Runs the generator. */
  // jOOQ declares that generating may throw any exception; there is nothing to do about one here
  // but let it end the program.
  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  public static void main(String[] args) throws Exception {
    String image = args[0];
    String migrations = args[1];
    String target = args[2];

    try (GenericContainer<?> postgres =
        new GenericContainer<>(DockerImageName.parse(image))
            .withEnv("POSTGRES_DB", DATABASE)
            .withEnv("POSTGRES_USER", USER)
            .withEnv("POSTGRES_PASSWORD", PASSWORD)
            .withExposedPorts(PORT)
            // PostgreSQL starts twice in a new container, and is only usable the second time.
            .waitingFor(
                Wait.forLogMessage(".*database system is ready to accept connections.*\\s", 2))) {
      postgres.start();
      String url =
          "jdbc:postgresql://"
              + postgres.getHost()
              + ":"
              + postgres.getMappedPort(PORT)
              + "/"
              + DATABASE;

      Flyway.configure()
          .dataSource(url, USER, PASSWORD)
          .locations("filesystem:" + migrations)
          .load()
          .migrate();

      GenerationTool.generate(
          new Configuration()
              .withJdbc(new Jdbc().withUrl(url).withUser(USER).withPassword(PASSWORD))
              .withGenerator(
                  new Generator()
                      .withDatabase(
                          new Database()
                              .withName("org.jooq.meta.postgres.PostgresDatabase")
                              .withInputSchema("public")
                              .withExcludes("flyway_schema_history"))
                      .withTarget(
                          new Target()
                              .withPackageName(
                                  "io.github.aleksamcode.collider.server.persistence.jooq")
                              .withDirectory(target))));
    }
  }
}
