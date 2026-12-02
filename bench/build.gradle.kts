import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.time.LocalDate

plugins {
    `java-library`
}

dependencies {
    implementation(project(":spark"))
    // The benchmark runs inside the image of the server, beside its jars, so Spark and the
    // logging are there already and are not brought along.
    compileOnly(libs.spark.core)
    compileOnly(libs.slf4j.api)
    // Writes the description of the machine. Spark brings the same library where it runs.
    implementation(libs.jackson.databind)

    // The same patched versions as in the spark module; see the note there.
    implementation(platform(libs.spark.patched.netty.bom))
    implementation(platform(libs.spark.patched.jackson.bom))
    implementation(platform(libs.spark.patched.log4j.bom))
    constraints {
        implementation(libs.spark.patched.guava)
        implementation(libs.spark.patched.lz4)
        implementation(libs.spark.patched.snappy)
    }

    testImplementation(libs.spark.core)
    testImplementation(libs.slf4j.api)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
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

// --- Running the benchmarks ("make bench") ---
//
// The measuring is done in containers, from the image of the server, so that the threads of one
// JVM and the workers of a cluster are measured in the same place and can be compared. This build
// file only starts them, in the order below, and gathers what they write.

/** A setting of the benchmarks, given as -Pname=value, or its default. */
fun setting(name: String, fallback: String): Provider<String> =
    providers.gradleProperty(name).orElse(fallback)

val beamSizes = setting("benchBeamSizes", "10000,100000,1000000,10000000")
val threads = setting("benchThreads", "1,2,4,8")
val workers = setting("benchWorkers", "1,2,4")
val workerCores = setting("benchWorkerCores", "2")
val driverMemory = setting("benchDriverMemory", "6g")
val executorMemory = setting("benchExecutorMemory", "6g")
val warmUpRuns = setting("benchWarmUpRuns", "3")
val timedRuns = setting("benchTimedRuns", "5")

val today: String = LocalDate.now().toString()
val results: Directory = layout.projectDirectory.dir("results")

interface Commands {
    @get:Inject val exec: ExecOperations
}

tasks.register("benchmark") {
    description = "Measures simulations on threads and on a cluster, into results/<date>."
    group = "benchmark"
    dependsOn(tasks.named("jar"))
    finalizedBy("report")

    val commands = objects.newInstance<Commands>().exec
    val root = rootProject.projectDir
    val javaVersion = rootProject.file(".java-version").readText().trim()
    val composeFile = layout.projectDirectory.file("compose.yaml").asFile.path
    val parts = layout.buildDirectory.dir("benchmark")
    val folder = setting("benchDate", today).map { results.dir(it).asFile }
    val skipImage = providers.gradleProperty("benchSkipImage").isPresent
    val program = "io.github.aleksamcode.collider.bench"

    doLast {
        /** Runs Docker, with what it writes to its standard output kept if asked for. */
        fun docker(arguments: List<String>, output: OutputStream? = null) {
            commands.exec {
                workingDir = root
                commandLine(listOf("docker") + arguments)
                environment("BENCH_WORKER_CORES", workerCores.get())
                environment("BENCH_EXECUTOR_MEMORY", executorMemory.get())
                if (output != null) {
                    standardOutput = output
                }
            }
        }

        /** What a command writes to its standard output, as text. */
        fun read(vararg command: String): String {
            val written = ByteArrayOutputStream()
            commands.exec {
                workingDir = root
                commandLine(*command)
                standardOutput = written
            }
            return written.toString(Charsets.UTF_8).trim()
        }

        val compose = listOf("compose", "--file", composeFile)

        /** Starts a program of the benchmarks in a container, and keeps its output in a file. */
        fun run(
            into: File,
            options: List<String>,
            jvm: List<String>,
            main: String,
            settings: List<String>,
        ) {
            into.outputStream().use { output ->
                docker(
                    compose + listOf("run", "--rm", "-T", "--no-deps") + options + "bench" +
                        jvm + "$program.$main" + settings,
                    output,
                )
            }
        }

        if (!skipImage) {
            docker(
                listOf(
                    "build", "--file", "server/Dockerfile",
                    "--build-arg", "JAVA_VERSION=$javaVersion",
                    "--tag", "spark-collider-api:local", ".",
                )
            )
        }

        // Everything is written beside the build first. The folder of results gets it only once
        // every measurement is there, so a run that fails leaves the results of an earlier one
        // as they were: the timings and the description of what they were measured on, together.
        val into = folder.get()
        val partsFolder =
            parts.get().asFile.apply {
                deleteRecursively()
                mkdirs()
            }
        val changed =
            if (read("git", "status", "--porcelain").isEmpty()) "" else ", with changes not committed"
        val matrix =
            listOf(
                "beamSizes=${beamSizes.get()}",
                "warmUpRuns=${warmUpRuns.get()}",
                "timedRuns=${timedRuns.get()}",
            )

        val environment = partsFolder.resolve("environment.json")
        run(
            environment,
            emptyList(),
            emptyList(),
            "Environment",
            listOf(
                "date=${into.name}",
                "commit=${read("git", "rev-parse", "--short", "HEAD")}$changed",
                "docker=${read("docker", "version", "--format", "{{.Server.Version}}")}",
                "threads=${threads.get()}",
                "workers=${workers.get()}",
                "workerCores=${workerCores.get()}",
                "driverMemory=${driverMemory.get()}",
                "executorMemory=${executorMemory.get()}",
            ) + matrix,
        )

        val driver = listOf("-Xmx${driverMemory.get()}")
        if (threads.get().isNotBlank()) {
            run(
                partsFolder.resolve("threads.csv"),
                emptyList(),
                driver,
                "BenchmarkMain",
                listOf("mode=threads", "units=${threads.get()}") + matrix,
            )
        }
        try {
            workers.get().split(",").map(String::trim).filter(String::isNotEmpty).forEach { count ->
                // A new cluster for every number of workers, so none starts with what another
                // left behind.
                docker(compose + listOf("down"))
                docker(
                    compose +
                        listOf(
                            "up", "--detach", "--wait",
                            "--scale", "spark-worker=$count",
                            "spark-master", "spark-worker",
                        )
                )
                run(
                    partsFolder.resolve("workers-$count.csv"),
                    // Under the name the executors are told to find the driver by.
                    listOf("--use-aliases"),
                    driver +
                        listOf(
                            "-Dspark.driver.host=bench",
                            "-Dspark.executor.memory=${executorMemory.get()}",
                        ),
                    "BenchmarkMain",
                    listOf(
                        "mode=workers",
                        "units=$count",
                        "master=spark://spark-master:7077",
                        "coresPerWorker=${workerCores.get()}",
                    ) + matrix,
                )
            }
        } finally {
            docker(compose + listOf("down"))
        }

        // One file of everything: the headings once, then the lines of every part.
        val files =
            partsFolder.listFiles().orEmpty().filter { it.extension == "csv" }.sortedBy { it.name }
        val lines = files.flatMap { it.readLines().drop(1) }.filter(String::isNotBlank)
        val headings = files.firstOrNull()?.useLines { it.first() }.orEmpty()
        val merged = partsFolder.resolve("results.merged")
        merged.writeText((listOf(headings) + lines).joinToString("\n", postfix = "\n"))

        // The two are replaced together or not at all. What is there now is kept aside first,
        // and put back if either of them cannot be written.
        val published =
            listOf(
                merged to into.resolve("results.csv"),
                environment to into.resolve("environment.json"),
            )
        val isNew = !into.exists()
        val kept = partsFolder.resolve("previous").apply { mkdirs() }
        into.mkdirs()
        published.forEach { (_, target) ->
            if (target.isFile) {
                target.copyTo(kept.resolve(target.name), overwrite = true)
            }
        }
        try {
            published.forEach { (staged, target) -> staged.copyTo(target, overwrite = true) }
        } catch (failure: Exception) {
            published.forEach { (_, target) ->
                val before = kept.resolve(target.name)
                try {
                    val untouched =
                        before.isFile && target.isFile &&
                            before.readBytes().contentEquals(target.readBytes())
                    if (untouched) {
                        // Never replaced, so there is nothing to put back.
                    } else if (before.isFile) {
                        before.copyTo(target, overwrite = true)
                    } else {
                        target.delete()
                    }
                } catch (notRestored: Exception) {
                    logger.warn("Could not put back ${target.relativeTo(root)}: $notRestored")
                }
            }
            if (isNew) {
                into.delete()
            }
            throw failure
        }
        logger.lifecycle("Measured ${lines.size} runs into ${into.relativeTo(root)}")
    }
}

// Writes the tables and the picture of a folder of results again, without measuring anything:
// the newest folder, or the one named with -PbenchDate=2026-12-02.
tasks.register<JavaExec>("report") {
    description = "Writes summary.md and chart.svg beside the results of a benchmark."
    group = "benchmark"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "io.github.aleksamcode.collider.bench.ReportMain"
    val resultsFolder = results.asFile
    val fallback = today
    val named = providers.gradleProperty("benchDate")
    // After a measurement the report is of the folder that was measured into, whatever else is
    // there. Only by itself does it look for the newest.
    val measuring = "${project.path}:benchmark"
    var measured = false
    gradle.taskGraph.whenReady { measured = hasTask(measuring) }
    val folder = {
        val newest =
            resultsFolder.listFiles().orEmpty().filter(File::isDirectory).maxOfOrNull { it.name }
        resultsFolder.resolve(named.orNull ?: (if (measured) null else newest) ?: fallback)
    }
    // A measurement that failed before it had results leaves none to write about.
    onlyIf("there are results to report") { folder().resolve("results.csv").isFile }
    argumentProviders.add(CommandLineArgumentProvider { listOf("folder=" + folder().path) })
}
