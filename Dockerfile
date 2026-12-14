# One image per runnable module, built from the repository with Docker alone (docs/adr/0012):
#   docker build --build-arg MODULE=csms-app .
# The JDK and JRE images must stay on the same Java version.

FROM eclipse-temurin:25.0.5.1_2-jdk-noble@sha256:e1a6ad3d4280bd8c0e501c240b51c85534caf2322a2ae9156fc64ed263f3892f AS build
ARG MODULE
# Extra Gradle options, empty by default. CI passes --offline when it has put every dependency in
# the cache mount: a build that is online still asks the repositories about artifacts it knows to
# be missing once that answer is a day old, and a rate limit on such a request fails the build.
ARG GRADLE_ARGS=""
WORKDIR /workspace
COPY . .
# The cache mount keeps downloaded dependencies between builds without putting them in a layer.
# Locked, because Compose builds several modules at once: Gradle processes in separate build
# containers cannot ask each other to release the cache, and time out waiting for its lock.
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    ./gradlew --no-daemon --quiet ${GRADLE_ARGS} ":${MODULE}:bootJar" \
    && java -Djarmode=tools -jar "${MODULE}/build/libs/${MODULE}.jar" \
        extract --layers --launcher --destination /extracted

FROM eclipse-temurin:25.0.5.1_2-jre-noble@sha256:22979b66470fe2b26bfe2716793388ddcc131cc6965772f1d0383c8154138fdd
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
# Ordered from the least to the most often changed, so a code change rebuilds only the last layer.
COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./
USER app
# The JVM reads the container memory limit; without a percentage it would use only a quarter.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "org.springframework.boot.loader.launch.JarLauncher"]
