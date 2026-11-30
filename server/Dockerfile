# The image of the server (the API). Built from the root of the repository:
#   docker build --file server/Dockerfile --build-arg JAVA_VERSION=25 .
# "make up-all" does that through Docker Compose, with the Java version in .java-version.

ARG JAVA_VERSION=25

# --- Build: compiles the server and gathers its jars. Nothing of this stage is in the image. ---
FROM eclipse-temurin:${JAVA_VERSION}-jdk AS build
WORKDIR /src
COPY . .
# The downloaded dependencies are kept between builds, outside the image.
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon :server:serverDistribution

# --- The image itself: Java and the server, nothing else. ---
FROM eclipse-temurin:${JAVA_VERSION}-jre

# The server does not run as root. Hadoop, which Spark uses for storage, asks the system for the
# name of the user it runs as, so the user has to exist and not only be a number.
RUN groupadd --system --gid 10001 collider \
    && useradd --system --uid 10001 --gid collider --create-home collider

WORKDIR /app
COPY --from=build /src/server/build/distribution/ /app/

USER collider

# Inside a container the server has to listen on every address to be reachable from outside it.
# Which addresses of the machine reach it is decided where the port is published.
ENV SERVER_HOST=0.0.0.0 \
    SERVER_PORT=8080
EXPOSE 8080

# "exec" form, so that the server receives the signal to stop and shuts down in order.
ENTRYPOINT ["java", "@/app/jvm.options", "-cp", "/app/lib/*", "io.github.aleksamcode.collider.server.ColliderServer"]
