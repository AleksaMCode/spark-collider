# Spark Collider: shortcuts for the commands used most often.

ifeq ($(OS),Windows_NT)
SHELL := cmd.exe
GRADLE := .\gradlew.bat
else
GRADLE := ./gradlew
endif

.PHONY: build test format format-check lint clean engine-test

# Compiles everything, checks formatting and runs all tests.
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

# Lints all Java code: Error Prone (while compiling), Checkstyle, PMD and SpotBugs.
lint:
	$(GRADLE) compileJava compileTestJava checkstyleMain checkstyleTest pmdMain pmdTest spotbugsMain spotbugsTest

clean:
	$(GRADLE) clean

# --- engine ---

engine-test:
	$(GRADLE) :engine:test
