package io.github.aleksamcode.collider.engine;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.library.GeneralCodingRules;
import java.io.Serializable;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.SplittableRandom;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

// TODO: Expand this as needed when Spark is added.

/** Rules about the structure of the engine's production code, checked on the compiled classes. */
@Tag("architecture")
class ArchitectureTest {

  // JavaClasses is the type ArchUnit rules take; there is no interface to use instead.
  @SuppressWarnings("PMD.LooseCoupling")
  private static final JavaClasses ENGINE =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("io.github.aleksamcode.collider.engine");

  /**
   * A simulation is reproducible only if every random choice derives from its seed. So nothing
   * except {@link Rng} may create a random generator or use one of the JDK's shared ones.
   */
  @Test
  void onlyRngCreatesRandomGenerators() {
    noClasses()
        .that()
        .doNotHaveFullyQualifiedName(Rng.class.getName())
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
        .check(ENGINE);
  }

  /** Records are the engine's data types, and Spark ships them between machines. */
  @Test
  void recordsAreSerializable() {
    classes()
        .that()
        .areRecords()
        .should()
        .beAssignableTo(Serializable.class)
        .because("Spark serialises the engine's data types to send them to executors")
        .check(ENGINE);
  }

  /** A class is either designed for extension, and then abstract, or closed to it. */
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
        .check(ENGINE);
  }

  /**
   * The engine reports through return values, exceptions and listeners, and leaves logging to the
   * applications that use it. Printing would also be far too slow inside the collision loop.
   */
  @Test
  void nothingWritesToStandardStreams() {
    GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS
        .because("the engine is silent; callers observe it through summaries and listeners")
        .check(ENGINE);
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
        .because("the engine is silent; callers observe it through summaries and listeners")
        .check(ENGINE);
  }

  @Test
  void theRulesSeeTheEngineClasses() {
    // Guards against the rules passing only because no classes were found.
    assertThat(ENGINE.contain(Particle.class)).isTrue();
    assertThat(ENGINE.contain(ArchitectureTest.class)).isFalse();
  }
}
