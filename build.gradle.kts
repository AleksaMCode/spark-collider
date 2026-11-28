import com.diffplug.gradle.spotless.SpotlessExtension

plugins {
    alias(libs.plugins.spotless) apply false
}

allprojects {
    group = "io.github.aleksamcode.collider"
    version = "0.1.0-SNAPSHOT"
}

// The Java version lives in .java-version, which CI and version managers read too.
val javaVersion = file(".java-version").readText().trim()

subprojects {
    plugins.withId("java") {
        configure<JavaPluginExtension> {
            toolchain {
                languageVersion = JavaLanguageVersion.of(javaVersion)
            }
        }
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
}
