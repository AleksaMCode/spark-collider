# Spark Collider: shortcuts for the commands used most often.

ifeq ($(OS),Windows_NT)
SHELL := cmd.exe
GRADLE := .\gradlew.bat
else
GRADLE := ./gradlew
endif

# Version of the OSV-Scanner Docker image, shared with the Security workflow.
OSV_SCANNER_VERSION := $(strip $(file < .osv-scanner-version))

.PHONY: build test coverage format format-check lint analyze architecture fmt lock audit clean engine-test spark-test

# Compiles everything and runs every check: format, lint, bug analysis, architecture and tests.
build:
	$(GRADLE) build

# Runs the tests of every module, except the architecture rules.
# New modules are picked up automatically.
test:
	$(GRADLE) test

# Runs the tests and writes a coverage report to build/reports/jacoco/test/html in each module.
coverage:
	$(GRADLE) test jacocoTestReport

# Formats all Java code with google-java-format.
format:
	$(GRADLE) spotlessApply

# Checks formatting without changing files.
format-check:
	$(GRADLE) spotlessCheck

# Lints all Java code with Checkstyle (Google style rules) and PMD.
lint:
	$(GRADLE) checkstyleMain checkstyleTest pmdMain pmdTest

# Looks for bug patterns: Error Prone and NullAway (both run while compiling), then SpotBugs.
analyze:
	$(GRADLE) compileJava compileTestJava spotbugsMain spotbugsTest

# Checks the architecture rules (ArchUnit tests tagged "architecture").
architecture:
	$(GRADLE) architectureTest

# Formats the code, then runs every code check: lint, bug analysis and architecture rules.
# The steps are recipe lines, not prerequisites, so they run one after another in this order
# even under "make -j": the checks must see the code after it has been formatted.
fmt:
	$(MAKE) format
	$(MAKE) lint
	$(MAKE) analyze
	$(MAKE) architecture

# Rewrites the gradle.lockfile of every module. Run after changing a dependency.
lock:
	$(GRADLE) lockDependencies --write-locks

# Scans the locked dependencies for known vulnerabilities with OSV-Scanner. Needs Docker.
audit:
	docker run --rm -v "$(CURDIR):/src" ghcr.io/google/osv-scanner:$(OSV_SCANNER_VERSION) scan source --recursive /src

clean:
	$(GRADLE) clean

# --- engine ---

engine-test:
	$(GRADLE) :engine:test

# --- spark ---

# Runs the Spark runner tests on a Spark context local to the test JVM.
spark-test:
	$(GRADLE) :spark:test
