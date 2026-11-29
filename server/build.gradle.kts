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

dependencies {
    api(project(":engine"))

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
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-serial", "-Xlint:-classfile"))
}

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
