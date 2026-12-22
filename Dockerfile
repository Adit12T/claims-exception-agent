# syntax=docker/dockerfile:1
FROM maven:3.9-eclipse-temurin-21 AS build
# Retry longer when Maven Central answers 429 (Too Many Requests).
ENV MAVEN_ARGS=-Daether.connector.http.retryHandler.count=8
WORKDIR /build
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline || true
COPY src ./src
# Tests run in CI (mvn verify); the image build only packages.
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package \
 && cp target/claims-exception-agent-0.2.0.jar /build/app.jar

FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S claims && adduser -S -G claims -u 10001 claims
WORKDIR /app
COPY --from=build /build/app.jar app.jar
USER claims
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=5s --start-period=40s --retries=6 \
  CMD wget -q -O /dev/null http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
