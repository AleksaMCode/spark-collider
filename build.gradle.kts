import com.diffplug.gradle.spotless.SpotlessExtension

plugins {
    alias(libs.plugins.spotless) apply false
}

allprojects {
    group = "io.github.aleksamcode.collider"
    version = "0.1.0-SNAPSHOT"
}

subprojects {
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
}
