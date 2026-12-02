plugins {
    // Lets Gradle download the JDK requested by the toolchain (Java 25) automatically.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "spark-collider"

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

include("engine")
include("spark")
include("server")
include("bench")
