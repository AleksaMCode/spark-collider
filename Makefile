# Spark Collider: shortcuts for the commands used most often.

ifeq ($(OS),Windows_NT)
SHELL := cmd.exe
GRADLE := .\gradlew.bat
else
GRADLE := ./gradlew
endif

.PHONY: build test format format-check lint analyze clean engine-test

# Compiles everything and runs every check: format, lint, bug analysis and tests.
build:
	$(GRADLE) build

# Runs the tests of every module. New modules are picked up automatically.
test:
	$(GRADLE) test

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

clean:
	$(GRADLE) clean

# --- engine ---

engine-test:
	$(GRADLE) :engine:test
