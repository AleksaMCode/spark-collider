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

.PHONY: build test test-all test-fresh integration-test coverage up up-all up-cluster cluster-check bench bench-report down purge format format-check lint analyze architecture fmt lock audit secrets image web-image clean jooq migrate migration run web web-install web-check web-build e2e api-client engine-test spark-test server-test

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

# Runs every test there is: the unit tests, architecture rules and integration tests of the
# server, the tests of the web interface, and the end-to-end tests of both together. Needs Docker,
# and the dependencies of the web interface ("make web-install").
test-all:
	$(GRADLE) test architectureTest integrationTest
	pnpm --dir web test
	pnpm --dir web e2e

# Like test-all, but runs every test even if nothing has changed since it last passed. Gradle
# normally skips those; the tests of the web interface always run. Only the tests are run again;
# the code is not compiled again. Needs Docker, and the dependencies of the web interface.
test-fresh:
	$(GRADLE) test --rerun architectureTest --rerun integrationTest --rerun
	pnpm --dir web test
	pnpm --dir web e2e

# Runs the unit and integration tests and writes a coverage report to
# build/reports/jacoco/test/html in each module. Needs Docker.
coverage:
	$(GRADLE) test integrationTest jacocoTestReport

# Formats all code: the Java code with google-java-format, the web interface with Prettier.
format:
	$(GRADLE) spotlessApply
	pnpm --dir web format

# Checks the formatting of all code without changing files.
format-check:
	$(GRADLE) spotlessCheck
	pnpm --dir web format:check

# Lints all code: the Java code with Checkstyle (Google style rules) and PMD, the web interface
# with oxlint.
lint:
	$(GRADLE) lint
	pnpm --dir web lint

# Looks for bugs without running anything: in the Java code bug patterns, with Error Prone and
# NullAway (both run while compiling) and then SpotBugs; in the web interface the types, with the
# TypeScript compiler.
analyze:
	$(GRADLE) analyze
	pnpm --dir web typecheck

# Checks the architecture rules (ArchUnit tests tagged "architecture").
architecture:
	$(GRADLE) architectureTest

# Formats all code, then runs every code check: lint, bug analysis and architecture rules. The
# web interface is formatted, linted and type-checked with the rest. Needs the dependencies of
# the web interface ("make web-install").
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

# Starts everything in Docker as "make up-all" does, with a Spark cluster beside it that the
# server runs its simulations on: a master and two workers, unless SPARK_WORKERS in .env says
# otherwise. The page of the master is on http://localhost:8081. Needs a .env file. Going back to
# Spark inside the server is "make down" and then "make up-all".
up-cluster: up
	docker compose --file compose.yaml --file compose.cluster.yaml --profile app up --detach --wait --build api web spark-master spark-worker

# A space, a tab and the end of a line, to take the lines of .env apart with.
empty :=
space := $(empty) $(empty)
tab := $(empty)	$(empty)
define newline


endef

# The lines of .env, each as one word: the spaces and tabs within a line are written as a marker,
# so that only the ends of the lines are left to part the words. Nothing if there is no .env.
env_blank := <blank>
env_lines = $(subst $(newline),$(space),$(subst $(tab),$(env_blank),$(subst $(space),$(env_blank),$(if $(wildcard .env),$(file < .env)))))

# What one line of .env sets the given setting to, or nothing if it does not set it. The line is
# read as Docker Compose reads it: it sets what its first word says, after an "export" if there is
# one, so a line that is a comment sets nothing, and neither does a comment after a value. Quotes
# around the value are not part of it.
env_setting = $(subst ",,$(subst ',,$(patsubst $(1)=%,%,$(filter $(1)=%,$(firstword $(filter-out export,$(wordlist 1,2,$(subst $(env_blank),$(space),$(2)))))))))

# The value a setting has in .env, or the given default if .env does not set it or is not there.
# Where it is set more than once, the last line counts, as for Docker Compose. Only that one
# setting is taken from the file: the rest of it, passwords included, is not read into this
# Makefile.
env_value = $(or $(lastword $(foreach line,$(env_lines),$(call env_setting,$(1),$(line)))),$(2))

# The value Docker Compose works with for a setting when it is started from here. One that is set
# where make was started, in the environment or after the name of the target, comes before .env,
# also when it is set to nothing; the given default stands in for nothing and for not set at all.
compose_value = $(if $(filter undefined,$(origin $(1))),$(call env_value,$(1),$(2)),$(or $($(1)),$(2)))

# Where "make cluster-check" finds the server and the Spark master that "make up-cluster" started:
# on the ports Docker Compose publishes them on. Either can be given instead, as in
# "make cluster-check CLUSTER_API_URL=http://localhost:9090".
CLUSTER_API_URL ?= http://localhost:$(call compose_value,SERVER_PORT,8080)
CLUSTER_SPARK_URL ?= http://localhost:$(call compose_value,SPARK_UI_PORT,8081)

# Checks the cluster started with "make up-cluster": that the server runs its simulations on the
# workers, and that a simulation gives the same results there as on Spark inside one JVM, also
# after it was stopped and continued. Run every time it is asked for: Gradle cannot see that the
# cluster changed.
cluster-check: export CLUSTER_API_URL := $(CLUSTER_API_URL)
cluster-check: export CLUSTER_SPARK_URL := $(CLUSTER_SPARK_URL)
cluster-check:
	$(GRADLE) :server:integrationTest --tests "*ClusterComparisonIntegrationTest" --rerun

# Measures how long a run of a simulation takes, for beams from ten thousand to ten million
# particles, on 1, 2, 4 and 8 threads of one JVM and on a Spark cluster of 1, 2 and 4 workers. All
# of it runs in containers of its own, beside anything else that is running, from the image of the
# server, which is built first. Takes about half an hour, and the machine should be left alone
# meanwhile. The results go to bench/results, in a folder named after the day, with the tables and
# the picture made of them; see bench/README.md. Needs Docker.
# A smaller measurement is asked for with settings of Gradle, as in
#   make bench BENCH="-PbenchBeamSizes=10000,100000 -PbenchWorkers=2"
bench:
	$(GRADLE) :bench:benchmark $(BENCH)

# Writes the tables and the picture of a benchmark again from its results, without measuring: of
# the newest, or of the one named, as in "make bench-report BENCH=-PbenchDate=2026-12-02".
bench-report:
	$(GRADLE) :bench:report $(BENCH)

# Stops the local development services, and the server, the web interface and the Spark cluster
# if they run in Docker. Their data stays in a Docker volume.
down:
	docker compose --file compose.yaml --file compose.cluster.yaml --profile app down

# Removes everything Docker holds of this project: the containers and networks of the stack and
# of the benchmarks, the two images built here, and the volumes. With the volumes go the database
# and the saved beams, for good, so it only runs when told that this is meant:
#   make purge CONFIRM=yes
# The images of Postgres, Silo and the like stay, as other projects may use them.
PURGE_PROJECTS := spark-collider collider-bench
PURGE_IMAGES := spark-collider-api:local spark-collider-web:local
purge:
ifeq ($(CONFIRM),yes)
	$(foreach project,$(PURGE_PROJECTS),docker compose --project-name $(project) down --volumes --remove-orphans$(newline)$(tab))
# The dash lets it pass when an image was never built, or was removed before.
	-docker image rm $(PURGE_IMAGES)
else
	$(error This deletes every simulation in the database and every saved beam. Run it as: make purge CONFIRM=yes)
endif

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

# Runs the end-to-end tests: the web interface in a browser, against a real server. They start a
# stack of their own in Docker, beside any other, and remove it again; the images are built from
# the code as it is first, which takes a few minutes the first time. Needs Docker. To run them
# against a stack that is already running, set E2E_BASE_URL, as to http://localhost:3000.
e2e:
	pnpm --dir web e2e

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
