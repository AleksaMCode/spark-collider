plugins {
    `java-library`
}

dependencies {
    api(project(":engine"))
    // Spark is on the compile classpath only: a cluster provides its own copy at run time, and
    // the application that embeds the driver decides how to package it.
    compileOnly(libs.spark.core)
    // Parquet support lives in Spark SQL.
    compileOnly(libs.spark.sql)
    // The logging API the module writes its few warnings to. Spark brings it at run time, along
    // with the logging system behind it.
    compileOnly(libs.slf4j.api)

    // Spark 4.3.0 pins some libraries at versions with known vulnerabilities. These raise them to
    // patched releases wherever Spark is on a classpath. A constraint or platform adds nothing by
    // itself: it only sets the version of a library something else already brings in.
    implementation(platform(libs.spark.patched.netty.bom))
    implementation(platform(libs.spark.patched.jackson.bom))
    implementation(platform(libs.spark.patched.log4j.bom))
    constraints {
        implementation(libs.spark.patched.guava)
        implementation(libs.spark.patched.lz4)
        implementation(libs.spark.patched.snappy)
        testRuntimeOnly(libs.spark.patched.aws.bundle)
    }

    testImplementation(libs.spark.core)
    testImplementation(libs.spark.sql)
    testImplementation(libs.slf4j.api)
    // The integration tests store snapshots in a throwaway S3-compatible container.
    testImplementation(libs.testcontainers)
    // Lets Spark read and write s3a:// locations.
    testRuntimeOnly(libs.hadoop.aws)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testImplementation(libs.archunit)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-serial"))
}

// Spark needs extra JVM options to run; the list is kept in the root build file.
tasks.withType<Test>().configureEach {
    @Suppress("UNCHECKED_CAST")
    jvmArgs(rootProject.extra["sparkJvmArgs"] as List<String>)
}
