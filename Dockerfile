# syntax=docker/dockerfile:1

FROM eclipse-temurin:21-jdk-jammy AS build
# The Maven wrapper verifies the distribution zip. The base image has neither unzip nor
# sha256sum's usual companions guaranteed, and without unzip the wrapper downloads a tar.gz
# whose checksum cannot match the pinned zip hash.
RUN apt-get update \
    && apt-get install -y --no-install-recommends unzip \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /workspace
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN ./mvnw -B -ntp -q dependency:go-offline
COPY src/ src/
COPY config/ config/
RUN ./mvnw -B -ntp -DskipTests package \
    && cp target/cmg-bedrock-service-*.jar /workspace/app.jar

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 cmg \
    && useradd --system --uid 10001 --gid cmg --home-dir /app --shell /usr/sbin/nologin cmg
WORKDIR /app
COPY --from=build /workspace/app.jar /app/app.jar
USER 10001:10001
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"
HEALTHCHECK --interval=15s --timeout=3s --start-period=25s --retries=5 \
  CMD curl -fsS http://127.0.0.1:8080/actuator/health >/dev/null || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
