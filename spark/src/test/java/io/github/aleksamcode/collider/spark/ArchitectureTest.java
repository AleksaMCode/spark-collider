package io.github.aleksamcode.collider.spark;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.library.GeneralCodingRules;
import io.github.aleksamcode.collider.engine.AbstractBeamRunner;
import java.io.Serializable;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.SplittableRandom;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;
import org.apache.spark.api.java.JavaSparkContext;
import org.apache.spark.api.java.function.Function2;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Rules about the structure of the Spark module's production code. */
@Tag("architecture")
class ArchitectureTest {

  // JavaClasses is the type ArchUnit rules take; there is no interface to use instead.
  @SuppressWarnings("PMD.LooseCoupling")
  private static final JavaClasses SPARK_MODULE =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("io.github.aleksamcode.collider.spark");

  /**
   * Functions passed to Spark are serialised and run on other machines. Records keep them to plain
   * data that is fixed once created.
   */
  @Test
  void functionsRunOnExecutorsAreRecords() {
    classes()
        .that()
        .implement(Function2.class)
        .should()
        .beRecords()
        .because("code shipped to executors must be immutable, serialisable data")
        .check(SPARK_MODULE);
  }

  /**
   * Code on an executor has no driver: it cannot start jobs, and a runner or a Spark context
   * captured by accident would be serialised along with it.
   */
  @Test
  void functionsRunOnExecutorsDoNotReachTheDriver() {
    noClasses()
        .that()
        .implement(Function2.class)
        .should()
        .dependOnClassesThat()
        .areAssignableTo(JavaSparkContext.class)
        .orShould()
        .dependOnClassesThat()
        .areAssignableTo(AbstractBeamRunner.class)
        .because("executor code must not hold on to driver objects")
        .check(SPARK_MODULE);
  }

  /** As in the engine: every random choice derives from the simulation seed through Rng. */
  @Test
  void nothingCreatesRandomGenerators() {
    noClasses()
        .should()
        .dependOnClassesThat()
        .belongToAnyOf(
            Random.class,
            SecureRandom.class,
            SplittableRandom.class,
            ThreadLocalRandom.class,
            RandomGeneratorFactory.class)
        .orShould()
        .callMethod(Math.class, "random")
        .orShould()
        .callMethod(RandomGenerator.class, "getDefault")
        .orShould()
        .callMethod(RandomGenerator.class, "of", String.class)
        .orShould()
        .callMethod(Collections.class, "shuffle", List.class)
        .because("every random choice must derive from the simulation seed through Rng")
        .check(SPARK_MODULE);
  }

  @Test
  void recordsAreSerializable() {
    classes()
        .that()
        .areRecords()
        .should()
        .beAssignableTo(Serializable.class)
        .because("Spark serialises them to send them between the driver and executors")
        .check(SPARK_MODULE);
  }

  @Test
  void concreteClassesAreFinal() {
    classes()
        .that()
        .areNotInterfaces()
        .and()
        .areNotEnums()
        .and()
        .doNotHaveModifier(JavaModifier.ABSTRACT)
        .should()
        .haveModifier(JavaModifier.FINAL)
        .because("only classes meant as base classes may be extended")
        .check(SPARK_MODULE);
  }

  /** Logging is left to the application that embeds the runner. */
  @Test
  void nothingWritesToStandardStreams() {
    GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS
        .because("the runner reports through summaries and listeners")
        .check(SPARK_MODULE);
  }

  /**
   * See {@link #nothingWritesToStandardStreams()}. ArchUnit's ready-made rule for this only notices
   * a logger stored in a field, so any use of the package is checked here instead.
   */
  @Test
  void nothingUsesJavaUtilLogging() {
    noClasses()
        .should()
        .dependOnClassesThat()
        .resideInAPackage("java.util.logging..")
        .because("the runner reports through summaries and listeners")
        .check(SPARK_MODULE);
  }

  @Test
  void rulesSeeTheSparkModuleClasses() {
    // Guards against the rules passing only because no classes were found.
    assertThat(SPARK_MODULE.contain(SparkBeamRunner.class)).isTrue();
    assertThat(SPARK_MODULE.contain(CollidePartition.class)).isTrue();
    assertThat(SPARK_MODULE.contain(ArchitectureTest.class)).isFalse();
  }
}
