# Spark Collider: shortcuts for the commands used most often.

ifeq ($(OS),Windows_NT)
SHELL := cmd.exe
GRADLE := .\gradlew.bat
# On Windows, Java keeps small socket files in the Temp folder for its own use. On some machines it cannot connect to them there, and then Gradle, the tests and the server all fail with
# "Unable to establish loopback connection". This keeps those files in the project's .gradle folder, where it works. Every Java program started from here picks the option up, and says so 
# in a line that begins "Picked up JAVA_TOOL_OPTIONS".
$(shell if not exist .gradle\sockets mkdir .gradle\sockets)
export JAVA_TOOL_OPTIONS := "-Djdk.net.unixdomain.tmpdir=$(CURDIR)/.gradle/sockets" $(JAVA_TOOL_OPTIONS)
else
GRADLE := ./gradlew
endif

# Version of the OSV-Scanner Docker image, shared with the Security workflow.
OSV_SCANNER_VERSION := $(strip $(file < .osv-scanner-version))

# Version of the Gitleaks Docker image, shared with the Security workflow.
GITLEAKS_VERSION := $(strip $(file < .gitleaks-version))

# The Java version the image of the server is built with, passed on to Docker Compose.
export JAVA_VERSION := $(strip $(file < .java-version))

# The versions the image of the web interface is built with, passed on to Docker Compose.
export NODE_VERSION := $(strip $(file < web/.node-version))
export NGINX_VERSION := $(strip $(file < .nginx-version))

# Versions of the images of the local services, passed on to Docker Compose.
export SILO_VERSION := $(strip $(file < .silo-version))
export POSTGRES_VERSION := $(strip $(file < .postgres-version))

.PHONY: build test test-all test-fresh integration-test coverage up up-all down format format-check lint analyze architecture fmt lock audit secrets image web-image clean jooq migrate migration run web web-install web-check web-build api-client engine-test spark-test server-test

# Compiles everything and runs every check that needs no Docker: format, lint, bug analysis,
# architecture and unit tests.
build:
	$(GRADLE) build

# Runs the unit tests of every module. Architecture rules and integration tests have their own
# targets. New modules are picked up automatically.
test:
	$(GRADLE) test

# Runs the integration tests, which start their own throwaway Docker containers. Needs Docker.
integration-test:
	$(GRADLE) integrationTest

# Runs every test there is: unit tests, architecture rules and integration tests. Needs Docker.
test-all:
	$(GRADLE) test architectureTest integrationTest

# Like test-all, but runs every test even if nothing has changed since it last passed. Gradle
# normally skips those. Only the tests are run again; the code is not compiled again. Needs Docker.
test-fresh:
	$(GRADLE) test --rerun architectureTest --rerun integrationTest --rerun

# Runs the unit and integration tests and writes a coverage report to
# build/reports/jacoco/test/html in each module. Needs Docker.
coverage:
	$(GRADLE) test integrationTest jacocoTestReport

# Formats all Java code with google-java-format.
format:
	$(GRADLE) spotlessApply

# Checks formatting without changing files.
format-check:
	$(GRADLE) spotlessCheck

# Lints all Java code with Checkstyle (Google style rules) and PMD.
lint:
	$(GRADLE) lint

# Looks for bug patterns: Error Prone and NullAway (both run while compiling), then SpotBugs.
analyze:
	$(GRADLE) analyze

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

# Regenerates the jOOQ classes from the database migrations, using a throwaway PostgreSQL
# container. Run it after adding or changing a migration, and commit the result. Needs Docker.
jooq:
	$(GRADLE) :server:generateJooq

# Applies the database migrations that have not been applied yet to the database in .env,
# without starting the server. Needs the database to be running ("make up").
migrate:
	$(GRADLE) :server:migrate

# Creates the next migration file, numbered one above the highest there is, to be filled with
# SQL: make migration name=add_simulation_name
migration:
	$(GRADLE) :server:newMigration -Pname=$(name)

# Scans the locked dependencies for known vulnerabilities with OSV-Scanner. Needs Docker.
audit:
	docker run --rm -v "$(CURDIR):/src" ghcr.io/google/osv-scanner:$(OSV_SCANNER_VERSION) scan source --recursive /src

# Looks through every commit for passwords, keys and tokens with Gitleaks, and shows where it
# found one without showing the secret itself. Only what is committed is looked at, so a .env
# file that git ignores is not. Needs Docker.
secrets:
	docker run --rm -v "$(CURDIR):/repo" ghcr.io/gitleaks/gitleaks:$(GITLEAKS_VERSION) git /repo --redact --no-banner

# Builds the Docker image of the server, named spark-collider-api:local. Needs Docker.
image:
	docker build --file server/Dockerfile --build-arg JAVA_VERSION=$(JAVA_VERSION) --tag spark-collider-api:local .

# Builds the Docker image of the web interface, named spark-collider-web:local. Needs Docker.
web-image:
	docker build --build-arg NODE_VERSION=$(NODE_VERSION) --build-arg NGINX_VERSION=$(NGINX_VERSION) --tag spark-collider-web:local web

# Starts the local development services: the database and the S3-compatible storage.
# Needs a .env file.
up:
	docker compose up --detach --wait postgres silo
	docker compose run --rm silo-init

# Starts the server with the settings in .env, on http://localhost:8080 unless they say otherwise.
# Needs the local services to be running ("make up").
run:
	$(GRADLE) :server:run

# Starts everything in Docker: the local services, the server and the web interface. The web
# interface is on http://localhost:3000 and the server on http://localhost:8080, unless WEB_PORT
# and SERVER_PORT in .env say otherwise. Their images are built first, which takes a few minutes
# the first time. Needs a .env file. Use this or "make run", not both: they want the same port.
up-all: up
	docker compose --profile app up --detach --wait --build api web

# Stops the local development services, and the server and the web interface if they run in
# Docker. Their data stays in a Docker volume.
down:
	docker compose --profile app down

# --- web interface ---

# Installs the dependencies of the web interface, exactly as the lock file names them. Needs
# Node.js and pnpm.
web-install:
	pnpm --dir web install --frozen-lockfile

# Starts the web interface for development, on http://localhost:5173. It passes /api on to the
# server on http://localhost:8080, so start that first, with "make run" or "make up-all".
web:
	pnpm --dir web dev

# Runs every check of the web interface: format, lint, types and tests.
web-check:
	pnpm --dir web check

# Builds the web interface into web/dist, as it is served when deployed.
web-build:
	pnpm --dir web build

# Brings the client of the web interface up to date with the API: writes the description the
# server serves to web/openapi.json, and generates web/src/api/generated from it. Run it after
# changing anything the API takes or gives, and commit the result. A test of the server fails
# while web/openapi.json is out of date.
api-client:
	$(GRADLE) :server:exportOpenApi
	pnpm --dir web api

clean:
	$(GRADLE) clean

# --- engine ---

engine-test:
	$(GRADLE) :engine:test

# --- spark ---

# Runs the Spark runner tests on a Spark context local to the test JVM.
spark-test:
	$(GRADLE) :spark:test

# --- server ---

server-test:
	$(GRADLE) :server:test
