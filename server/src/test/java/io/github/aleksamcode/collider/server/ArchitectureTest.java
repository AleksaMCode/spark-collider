package io.github.aleksamcode.collider.server;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.library.GeneralCodingRules;
import io.github.aleksamcode.collider.server.persistence.Database;
import io.github.aleksamcode.collider.server.simulation.Simulation;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Rules about the structure of the server's production code. */
@Tag("architecture")
class ArchitectureTest {

  private static final String PERSISTENCE = "..server.persistence..";
  private static final String SPARK = "..server.spark..";

  /**
   * Names of the classes generated while compiling: wiring, routes and validation. They are not
   * ours to shape, so the rules about how classes are written leave them out.
   */
  private static final String GENERATED =
      ".*([$]DI|[$]Route|ValidationAdapter|GeneratedValidatorComponent).*";

  // JavaClasses is the type ArchUnit rules take; there is no interface to use instead.
  @SuppressWarnings("PMD.LooseCoupling")
  private static final JavaClasses SERVER =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("io.github.aleksamcode.collider.server");

  /**
   * The database is reached through the repository interfaces. Keeping SQL, jOOQ and the connection
   * pool in one package means the rest of the server never depends on how data is stored.
   */
  @Test
  void onlyPersistenceTalksToTheDatabase() {
    noClasses()
        .that()
        .resideOutsideOfPackage(PERSISTENCE)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("org.jooq..", "com.zaxxer.hikari..", "org.flywaydb..", "java.sql..")
        .because("only the persistence package may know how data is stored")
        .check(SERVER);
  }

  /**
   * Simulations are run through the {@code BeamSessions} interface. Keeping Spark, Hadoop and our
   * own Spark runner in one package means the rest of the server never depends on what does the
   * computing.
   */
  @Test
  void onlyTheSparkPackageTalksToSpark() {
    noClasses()
        .that()
        .resideOutsideOfPackage(SPARK)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(
            "org.apache.spark..", "org.apache.hadoop..", "io.github.aleksamcode.collider.spark..")
        .because("only the spark package may know how simulations are computed")
        .check(SERVER);
  }

  /**
   * The simulation package holds the server's own model and what can be done with it, and must not
   * depend on how data is stored or computed.
   */
  @Test
  void simulationsDoNotDependOnPersistenceOrSpark() {
    noClasses()
        .that()
        .resideInAPackage("..server.simulation..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(PERSISTENCE, SPARK)
        .because("persistence and spark implement what this package asks for, not the reverse")
        .check(SERVER);
  }

  /** The wiring is described in one place, so no other class carries injection annotations. */
  @Test
  void onlyTheWiringUsesTheInjectionLibrary() {
    noClasses()
        .that()
        .resideOutsideOfPackage("io.github.aleksamcode.collider.server")
        .and()
        .haveNameNotMatching(GENERATED)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("io.avaje.inject..", "jakarta.inject..")
        .because("classes are wired together in ServerBeans, not by annotations of their own")
        .check(SERVER);
  }

  @Test
  void concreteClassesAreFinal() {
    classes()
        .that()
        .resideOutsideOfPackage("..persistence.jooq..")
        .and()
        .areNotInterfaces()
        .and()
        .areNotEnums()
        .and()
        .doNotHaveModifier(JavaModifier.ABSTRACT)
        // Helper classes the compiler adds, for example for a switch over an enum.
        .and()
        .doNotHaveModifier(JavaModifier.SYNTHETIC)
        .and()
        .haveNameNotMatching(GENERATED)
        .should()
        .haveModifier(JavaModifier.FINAL)
        .because("only classes meant as base classes may be extended")
        .check(SERVER);
  }

  /** The server logs through SLF4J; nothing prints directly. */
  @Test
  void nothingWritesToStandardStreams() {
    GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS
        .because("output goes through the logging system")
        .check(SERVER);
  }

  @Test
  void nothingUsesJavaUtilLogging() {
    noClasses()
        .should()
        .dependOnClassesThat()
        .resideInAPackage("java.util.logging..")
        .because("output goes through SLF4J")
        .check(SERVER);
  }

  @Test
  void rulesSeeTheServerClasses() {
    // Guards against the rules passing only because no classes were found.
    assertThat(SERVER.contain(Simulation.class)).isTrue();
    assertThat(SERVER.contain(Database.class)).isTrue();
    assertThat(SERVER.contain(ArchitectureTest.class)).isFalse();
  }
}
