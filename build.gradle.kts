import com.diffplug.gradle.spotless.SpotlessExtension
import com.github.spotbugs.snom.Confidence
import com.github.spotbugs.snom.Effort
import com.github.spotbugs.snom.SpotBugsExtension
import com.github.spotbugs.snom.SpotBugsTask
import net.ltgt.gradle.errorprone.errorprone

plugins {
    alias(libs.plugins.spotless) apply false
    alias(libs.plugins.spotbugs) apply false
    alias(libs.plugins.errorprone) apply false
}

allprojects {
    group = "io.github.aleksamcode.collider"
    version = "0.1.0-SNAPSHOT"
}

// The Java version lives in .java-version, which CI and version managers read too.
val javaVersion = file(".java-version").readText().trim()

// The version of the Silo image (S3-compatible storage), shared with Docker Compose.
val siloVersion = file(".silo-version").readText().trim()

// The version of the PostgreSQL image, shared with Docker Compose.
val postgresVersion = file(".postgres-version").readText().trim()

// Spark reaches into JDK internals, which the module system only allows when asked. This is the
// list Spark itself passes to the JVM (org.apache.spark.launcher.JavaModuleOptions). Every JVM
// that runs Spark needs it: the tests of the modules that use Spark, and the server.
extra["sparkJvmArgs"] =
    listOf(
        "-XX:+IgnoreUnrecognizedVMOptions",
        "--add-modules=jdk.incubator.vector",
        "--enable-native-access=ALL-UNNAMED",
        "--add-opens=java.base/java.lang=ALL-UNNAMED",
        "--add-opens=java.base/java.lang.invoke=ALL-UNNAMED",
        "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED",
        "--add-opens=java.base/java.io=ALL-UNNAMED",
        "--add-opens=java.base/java.net=ALL-UNNAMED",
        "--add-opens=java.base/java.nio=ALL-UNNAMED",
        "--add-opens=java.base/java.util=ALL-UNNAMED",
        "--add-opens=java.base/java.util.concurrent=ALL-UNNAMED",
        "--add-opens=java.base/java.util.concurrent.atomic=ALL-UNNAMED",
        "--add-opens=java.base/jdk.internal.ref=ALL-UNNAMED",
        "--add-opens=java.base/sun.nio.ch=ALL-UNNAMED",
        "--add-opens=java.base/sun.nio.cs=ALL-UNNAMED",
        "--add-opens=java.base/sun.util.calendar=ALL-UNNAMED",
        "-Djdk.reflect.useDirectMethodHandle=false",
        "-Dio.netty.tryReflectionSetAccessible=true",
    )

subprojects {
    plugins.withId("java") {
        configure<JavaPluginExtension> {
            toolchain {
                languageVersion = JavaLanguageVersion.of(javaVersion)
            }
        }
    }

    // Spark brings in jjwt for a filter that checks tokens on its web pages (JWSFilter), which
    // nothing here switches on. Every release of jjwt up to 0.13.0, the newest, can be made to run
    // out of memory by a crafted token (CVE-2026-142242), so it is left out. Spark itself can be
    // built without it. Remove this once Spark brings a release of jjwt that is fixed.
    plugins.withId("java") {
        configurations.configureEach { exclude(group = "io.jsonwebtoken") }
    }

    // Every Java module is formatted with google-java-format. "spotlessCheck" runs as part of
    // "check", so a build fails on unformatted code; "spotlessApply" fixes it.
    plugins.withId("java") {
        apply(plugin = "com.diffplug.spotless")
        configure<SpotlessExtension> {
            java {
                target("src/**/*.java")
                googleJavaFormat(libs.versions.googleJavaFormat.get())
                removeUnusedImports()
            }
        }
    }

    // Every Java module is linted with Checkstyle, using the Google style rules that ship inside
    // the Checkstyle jar, minus the exceptions in config/checkstyle/suppressions.xml. Any warning
    // fails the build.
    plugins.withId("java") {
        apply(plugin = "checkstyle")
        configure<CheckstyleExtension> {
            toolVersion = libs.versions.checkstyle.get()
            val checkstyleJar =
                configurations.named("checkstyle").map { files ->
                    files.first { it.name.startsWith("checkstyle-") }
                }
            config = resources.text.fromArchiveEntry(checkstyleJar, "google_checks.xml")
            configProperties =
                mapOf(
                    "org.checkstyle.google.suppressionfilter.config" to
                        rootProject.file("config/checkstyle/suppressions.xml").path
                )
            maxWarnings = 0
        }
    }

    // Every Java module is also checked with PMD, which looks for likely bugs and bad practice.
    // The rules are in config/pmd/ruleset.xml. Any violation fails the build.
    plugins.withId("java") {
        apply(plugin = "pmd")
        configure<PmdExtension> {
            toolVersion = libs.versions.pmd.get()
            ruleSets = emptyList()
            ruleSetFiles = files(rootProject.file("config/pmd/ruleset.xml"))
            isConsoleOutput = true
        }
    }

    // Every Java module is also analysed with SpotBugs, which inspects the compiled classes for
    // bug patterns. Any finding fails the build, apart from the exceptions in
    // config/spotbugs/exclude.xml. Reports are in build/reports/spotbugs.
    plugins.withId("java") {
        apply(plugin = "com.github.spotbugs")
        configure<SpotBugsExtension> {
            toolVersion = libs.versions.spotbugs.get()
            effort = Effort.MAX
            reportLevel = Confidence.MEDIUM
            excludeFilter = rootProject.file("config/spotbugs/exclude.xml")
        }
        tasks.withType<SpotBugsTask>().configureEach {
            reports.create("html") { required = true }
            reports.create("xml") { required = true }
        }
    }

    // Every Java module is compiled with Error Prone, which adds bug checks to the compiler
    // itself. Compiler and Error Prone warnings are treated as errors.
    //
    // NullAway is an Error Prone check for null safety: in our packages nothing may be null
    // unless it is marked @Nullable. Tests are exempt, because they pass null on purpose to
    // check that it is rejected.
    plugins.withId("java") {
        apply(plugin = "net.ltgt.errorprone")
        dependencies {
            add("errorprone", libs.errorprone.core)
            add("errorprone", libs.nullaway)
        }
        tasks.withType<JavaCompile>().configureEach {
            options.compilerArgs.add("-Werror")
            options.errorprone {
                option("NullAway:AnnotatedPackages", "io.github.aleksamcode.collider")
                if (name.contains("Test")) {
                    disable("NullAway")
                } else {
                    error("NullAway")
                }
            }
        }
    }

    // Tests run on the JUnit Platform. Two kinds of test are kept out of "test" and run in their
    // own tasks:
    //  - architecture rules (tagged "architecture") run in "architectureTest", part of "check"
    //  - integration tests run in "integrationTest". They start Docker containers, so they are
    //    not part of "check" and have to be asked for. A module keeps them either in their own
    //    source folder, src/integrationTest, or among its unit tests, tagged "integration".
    plugins.withId("java") {
        tasks.withType<Test>().configureEach {
            testLogging {
                events("failed", "skipped")
                showStandardStreams = false
            }
        }
        tasks.named<Test>("test") {
            useJUnitPlatform { excludeTags("architecture", "integration") }
        }
        val testSourceSet = extensions.getByType<SourceSetContainer>()["test"]
        val architectureTest =
            tasks.register<Test>("architectureTest") {
                description = "Checks the architecture rules (tests tagged \"architecture\")."
                group = "verification"
                testClassesDirs = testSourceSet.output.classesDirs
                classpath = testSourceSet.runtimeClasspath
                useJUnitPlatform { includeTags("architecture") }
                // A module without architecture rules is fine.
                failOnNoDiscoveredTests = false
            }
        tasks.named("check") { dependsOn(architectureTest) }
        val sourceSets = extensions.getByType<SourceSetContainer>()
        val ownIntegrationFolder = file("src/integrationTest").isDirectory
        val integrationSourceSet =
            if (ownIntegrationFolder) {
                // Sees the main code and everything the unit tests may use.
                val created =
                    sourceSets.create("integrationTest") {
                        compileClasspath += sourceSets["main"].output
                        runtimeClasspath += sourceSets["main"].output
                    }
                configurations["integrationTestImplementation"].extendsFrom(
                    configurations["testImplementation"]
                )
                configurations["integrationTestRuntimeOnly"].extendsFrom(
                    configurations["testRuntimeOnly"]
                )
                created
            } else {
                testSourceSet
            }
        tasks.register<Test>("integrationTest") {
            description = "Runs the integration tests. Needs Docker."
            group = "verification"
            testClassesDirs = integrationSourceSet.output.classesDirs
            classpath = integrationSourceSet.runtimeClasspath
            useJUnitPlatform {
                if (!ownIntegrationFolder) {
                    includeTags("integration")
                }
            }
            // A module without integration tests is fine.
            failOnNoDiscoveredTests = false
            shouldRunAfter(tasks.named("test"))
            // The images of the services the tests start; see .silo-version and
            // .postgres-version.
            systemProperty("collider.silo.image", "pgsty/silo:$siloVersion")
            systemProperty("collider.postgres.image", "postgres:$postgresVersion")
        }
    }

    // The exact version of every dependency, including transitive ones, is pinned in each
    // module's gradle.lockfile. That keeps builds reproducible and is what the dependency
    // vulnerability scan reads. After changing a dependency, run "make lock" to update the files.
    plugins.withId("java") {
        val lockedConfigurations =
            listOf(
                "compileClasspath",
                "runtimeClasspath",
                "testCompileClasspath",
                "testRuntimeClasspath",
                "annotationProcessor",
                "testAnnotationProcessor",
                "integrationTestCompileClasspath",
                "integrationTestRuntimeClasspath",
            )
        configurations
            .matching { it.name in lockedConfigurations }
            .configureEach { resolutionStrategy.activateDependencyLocking() }
        dependencyLocking { lockMode = LockMode.STRICT }

        tasks.register("lockDependencies") {
            description = "Resolves the locked configurations; run with --write-locks."
            group = "build setup"
            notCompatibleWithConfigurationCache("Resolves configurations at execution time")
            doFirst {
                require(gradle.startParameter.isWriteDependencyLocks) {
                    "Run this task with --write-locks (or use \"make lock\")."
                }
            }
            doLast {
                lockedConfigurations.forEach { configurations.findByName(it)?.resolve() }
            }
        }
    }

    // One task per kind of check, covering every source folder of a module, so the Makefile
    // and CI need not list them: "lint" is Checkstyle and PMD, "analyze" is Error Prone and
    // NullAway (by compiling) and SpotBugs.
    plugins.withId("java") {
        val checkstyleAll =
            tasks.register("checkstyleAll") {
                description = "Runs Checkstyle on every source folder."
                group = "verification"
                dependsOn(tasks.withType<Checkstyle>())
            }
        val pmdAll =
            tasks.register("pmdAll") {
                description = "Runs PMD on every source folder."
                group = "verification"
                dependsOn(tasks.withType<Pmd>())
            }
        val compileAll =
            tasks.register("compileAll") {
                description = "Compiles every source folder, which runs Error Prone and NullAway."
                group = "verification"
                dependsOn(tasks.withType<JavaCompile>())
            }
        val spotbugsAll =
            tasks.register("spotbugsAll") {
                description = "Runs SpotBugs on every source folder."
                group = "verification"
                dependsOn(tasks.withType<SpotBugsTask>())
            }
        tasks.register("lint") {
            description = "Lints the code with Checkstyle and PMD."
            group = "verification"
            dependsOn(checkstyleAll, pmdAll)
        }
        tasks.register("analyze") {
            description = "Looks for bug patterns with Error Prone, NullAway and SpotBugs."
            group = "verification"
            dependsOn(compileAll, spotbugsAll)
        }
    }

    // Test coverage is measured with JaCoCo while "test" runs. "jacocoTestReport" then writes an
    // HTML report to read locally and an XML report for Codecov, in build/reports/jacoco/test.
    plugins.withId("java") {
        apply(plugin = "jacoco")
        configure<JacocoPluginExtension> { toolVersion = libs.versions.jacoco.get() }
        // Coverage counts whichever test tasks have run: unit tests always, and integration
        // tests when they were run as well.
        val coverageData =
            files(
                    layout.buildDirectory.file("jacoco/test.exec"),
                    layout.buildDirectory.file("jacoco/integrationTest.exec"),
                )
                .filter { it.exists() }
        tasks.named<JacocoReport>("jacocoTestReport") {
            dependsOn(tasks.named("test"))
            mustRunAfter(tasks.named("integrationTest"))
            executionData.setFrom(coverageData)
            reports {
                xml.required = true
                html.required = true
            }
        }
        // Minimum coverage per module: 90% of lines and 85% of branches. The task is not part
        // of "check" yet, so nothing enforces it until it is run explicitly.
        tasks.named<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
            dependsOn(tasks.named("test"))
            mustRunAfter(tasks.named("integrationTest"))
            executionData.setFrom(coverageData)
            violationRules {
                rule {
                    limit {
                        counter = "LINE"
                        value = "COVEREDRATIO"
                        minimum = "0.90".toBigDecimal()
                    }
                    limit {
                        counter = "BRANCH"
                        value = "COVEREDRATIO"
                        minimum = "0.85".toBigDecimal()
                    }
                }
            }
        }
    }
}
