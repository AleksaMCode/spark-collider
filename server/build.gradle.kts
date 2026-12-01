import com.diffplug.gradle.spotless.SpotlessExtension
import net.ltgt.gradle.errorprone.errorprone

plugins {
    `java-library`
}

// Source folders besides main, test and integrationTest:
//  - generated: the jOOQ classes for the database schema. They are produced by "generateJooq"
//    and committed, so an ordinary build needs no database. They are not formatted or checked.
//  - codegen: the small program that produces them.
val generated: SourceSet = sourceSets.create("generated")
val codegen: SourceSet = sourceSets.create("codegen")

sourceSets {
    main {
        compileClasspath += generated.output
        runtimeClasspath += generated.output
    }
    test {
        compileClasspath += generated.output
        runtimeClasspath += generated.output
    }
    named("integrationTest") {
        compileClasspath += generated.output
        runtimeClasspath += generated.output
    }
}

// The classpaths above only serve this module's own compiling and testing. The generated classes
// are needed wherever the server runs, so they also go into its jar and into the class folders
// other modules get when they depend on this one.
tasks.named<Jar>("jar") { from(generated.output) }
listOf("apiElements", "runtimeElements").forEach { elements ->
    configurations[elements].outgoing.variants.named("classes") {
        artifact(generated.java.classesDirectory) {
            type = ArtifactTypeDefinition.JVM_CLASS_DIRECTORY
            builtBy(tasks.named(generated.compileJavaTaskName))
        }
    }
}

// Fails the build if the jar lacks the generated classes, which no test would notice: tests run
// from the class folders, not from the jar.
val verifyJar =
    tasks.register("verifyJar") {
        description = "Checks that the jar holds the generated jOOQ classes."
        group = "verification"
        val jar = tasks.named<Jar>("jar").flatMap { it.archiveFile }
        inputs.file(jar)
        val jarFiles = zipTree(jar)
        doLast {
            val expected = "io/github/aleksamcode/collider/server/persistence/jooq/Tables.class"
            check(jarFiles.matching { include(expected) }.files.isNotEmpty()) {
                "${jar.get().asFile.name} does not contain $expected"
            }
        }
    }
tasks.named("check") { dependsOn(verifyJar) }

dependencies {
    api(project(":engine"))
    implementation(project(":spark"))

    // The server is the Spark driver, so unlike the spark module it brings Spark with it.
    implementation(libs.spark.core)
    implementation(libs.spark.sql)
    // Lets Spark read and write s3a:// locations, where the snapshots are kept.
    runtimeOnly(libs.hadoop.aws)
    // The same patched versions as in the spark module; see the note there.
    implementation(platform(libs.spark.patched.netty.bom))
    implementation(platform(libs.spark.patched.log4j.bom))
    constraints {
        implementation(libs.spark.patched.guava)
        implementation(libs.spark.patched.lz4)
        implementation(libs.spark.patched.snappy)
        runtimeOnly(libs.spark.patched.aws.bundle)
    }

    // Wires the server's objects together. The generator writes the wiring code while compiling.
    implementation(libs.avaje.inject)
    annotationProcessor(libs.avaje.inject.generator)

    // The web server, and the generators that turn annotated controllers into its routes and
    // into the OpenAPI description of the API.
    implementation(libs.javalin)
    // Serves the Swagger page that shows the OpenAPI description and lets requests be tried.
    implementation(libs.javalin.swagger.plugin)
    implementation(libs.avaje.http.api)
    implementation(libs.avaje.http.api.javalin)
    annotationProcessor(libs.avaje.http.javalin.generator)
    // Names the API in its OpenAPI description. Only read while compiling.
    compileOnly(libs.swagger.annotations)

    // Checks requests against the constraints written on the request types.
    implementation(libs.avaje.validator)
    implementation(libs.avaje.validator.constraints)
    implementation(libs.avaje.validator.http.plugin)
    annotationProcessor(libs.avaje.validator.generator)

    // Marks the few values that may be absent, for NullAway.
    implementation(libs.jspecify)

    // Writes dates and times in JSON.
    implementation(libs.jackson.datatype.jsr310)

    implementation(platform(libs.spark.patched.jackson.bom))
    implementation(libs.jackson.databind)
    implementation(libs.jooq)
    implementation(libs.flyway.core)
    implementation(libs.hikari)
    implementation(libs.smallrye.config)
    implementation(libs.slf4j.api)
    runtimeOnly(libs.flyway.postgresql)
    runtimeOnly(libs.postgresql)

    "generatedImplementation"(libs.jooq)

    "codegenImplementation"(libs.jooq.codegen)
    "codegenImplementation"(libs.flyway.core)
    "codegenImplementation"(libs.testcontainers)
    "codegenRuntimeOnly"(libs.flyway.postgresql)
    "codegenRuntimeOnly"(libs.postgresql)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testImplementation(libs.archunit)
    testRuntimeOnly(libs.junit.platform.launcher)

    "integrationTestImplementation"(libs.testcontainers)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    // "classfile" is switched off because a library the configuration API ships with refers to
    // annotations it does not include, which the compiler would otherwise warn about every time.
    // "processing" is switched off because it warns about every annotation no annotation processor
    // asks for, such as the Jackson ones, which are read at run time.
    options.compilerArgs.addAll(
        listOf("-Xlint:all", "-Xlint:-serial", "-Xlint:-classfile", "-Xlint:-processing")
    )
}

// The wiring code Avaje Inject generates is compiled together with ours, but is not ours to
// check.
tasks.named<JavaCompile>("compileJava") {
    options.errorprone {
        disableWarningsInGeneratedCode = true
        option("NullAway:TreatGeneratedAsUnannotated", "true")
    }
}

// Spark needs extra JVM options to run; the list is kept in the root build file.
@Suppress("UNCHECKED_CAST")
val sparkJvmArgs = rootProject.extra["sparkJvmArgs"] as List<String>
tasks.withType<Test>().configureEach { jvmArgs(sparkJvmArgs) }

// The generated classes are not ours to tidy: no formatting, linting or analysis, and their
// warnings do not fail the build.
tasks.named<JavaCompile>(generated.compileJavaTaskName) {
    options.compilerArgs.removeAll(listOf("-Werror", "-Xlint:all"))
    options.errorprone.enabled = false
}
listOf("checkstyleGenerated", "pmdGenerated", "spotbugsGenerated").forEach { name ->
    tasks.named(name) { enabled = false }
}
configure<SpotlessExtension> {
    java { targetExclude("src/generated/**") }
}

// Regenerates the jOOQ classes from the migrations. Run it, through "make jooq", after adding or
// changing a migration, and commit the result. It starts a throwaway PostgreSQL container, so it
// needs Docker.
tasks.register<JavaExec>("generateJooq") {
    description = "Regenerates the jOOQ classes from the database migrations. Needs Docker."
    group = "build setup"
    classpath = codegen.runtimeClasspath
    mainClass = "io.github.aleksamcode.collider.server.codegen.GenerateJooq"
    args(
        "postgres:" + rootProject.file(".postgres-version").readText().trim(),
        layout.projectDirectory.dir("src/main/resources/db/migration").asFile.path,
        layout.projectDirectory.dir("src/generated/java").asFile.path,
    )
}

// Applies the migrations to the database named in the settings (.env), without starting the
// server. Run it through "make migrate".
tasks.register<JavaExec>("migrate") {
    description = "Applies the database migrations to the database in the settings."
    group = "application"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "io.github.aleksamcode.collider.server.persistence.MigrateDatabase"
    // The settings are read from the .env file in the directory the program runs in.
    workingDir = rootProject.projectDir
}

// Starts the server with the settings in .env. Run it through "make run".
tasks.register<JavaExec>("run") {
    description = "Starts the server."
    group = "application"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "io.github.aleksamcode.collider.server.ColliderServer"
    // The settings are read from the .env file in the directory the program runs in.
    workingDir = rootProject.projectDir
    jvmArgs(sparkJvmArgs)
}

// Writes the JVM options Spark needs into a file the "java" command can read ("java @file").
val serverJvmOptions =
    tasks.register("serverJvmOptions") {
        description = "Writes the JVM options the server needs into a file."
        group = "distribution"
        val options = sparkJvmArgs
        val file = layout.buildDirectory.file("jvm-options/jvm.options")
        inputs.property("options", options)
        outputs.file(file)
        doLast { file.get().asFile.writeText(options.joinToString("\n", postfix = "\n")) }
    }

// Gathers what the server needs to run without Gradle into build/distribution: every jar in
// "lib", and the JVM options in "jvm.options". The image of the server is built from it (see
// server/Dockerfile), and it is started with
//   java @jvm.options -cp "lib/*" io.github.aleksamcode.collider.server.ColliderServer
tasks.register<Sync>("serverDistribution") {
    description = "Gathers the jars and JVM options the server needs to run without Gradle."
    group = "distribution"
    into(layout.buildDirectory.dir("distribution"))
    from(serverJvmOptions)
    into("lib") {
        from(tasks.named("jar"))
        from(configurations.runtimeClasspath)
        // Two different jars with one name would silently replace each other.
        duplicatesStrategy = DuplicatesStrategy.FAIL
    }
}

// Writes the OpenAPI description of the API, as the server serves it, to web/openapi.json, which
// the client of the web interface is generated from. Run it through "make api-client".
tasks.register<JavaExec>("exportOpenApi") {
    description = "Writes the OpenAPI description of the API to web/openapi.json."
    group = "application"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "io.github.aleksamcode.collider.server.api.ExportOpenApi"
    args(rootProject.layout.projectDirectory.file("web/openapi.json").asFile.path)
}

// The test that compares web/openapi.json with what the server serves has to run again when
// that file changes.
tasks.named<Test>("test") {
    inputs.file(rootProject.layout.projectDirectory.file("web/openapi.json"))
        .withPropertyName("committedOpenApi")
        .withPathSensitivity(PathSensitivity.NONE)
}

// Creates the next migration file, numbered one above the highest there is, ready to be filled
// with SQL. Run it through "make migration name=add_simulation_name".
tasks.register("newMigration") {
    description = "Creates an empty migration file: -Pname=what_it_does"
    group = "build setup"
    val migrations = layout.projectDirectory.dir("src/main/resources/db/migration")
    val migrationName = providers.gradleProperty("name")
    doLast {
        val name = migrationName.orNull?.trim().orEmpty()
        require(Regex("[a-z][a-z0-9_]*").matches(name)) {
            "Give the migration a name in lower case with underscores, for example: " +
                "make migration name=add_simulation_name"
        }
        val versioned = Regex("V(\\d+)__.+\\.sql")
        val existing =
            migrations.asFile.listFiles().orEmpty().mapNotNull { file ->
                versioned.matchEntire(file.name)?.groupValues?.get(1)?.toInt()
            }
        val created = migrations.file("V${(existing.maxOrNull() ?: 0) + 1}__$name.sql").asFile
        created.writeText("-- ${name.replace('_', ' ').replaceFirstChar(Char::uppercase)}.\n")
        logger.lifecycle("Created ${created.relativeTo(rootProject.projectDir)}")
    }
}
