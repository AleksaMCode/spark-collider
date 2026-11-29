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

// Spark reaches into JDK internals, which the module system only allows when asked. This is the
// list Spark itself passes to the JVM (org.apache.spark.launcher.JavaModuleOptions).
tasks.withType<Test>().configureEach {
    jvmArgs(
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
}
