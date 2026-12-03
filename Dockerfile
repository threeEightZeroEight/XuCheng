# syntax=docker/dockerfile:1

# ---- frontend build ----
FROM node:20-alpine AS web
WORKDIR /web
COPY web/package.json web/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci
COPY web/ ./
RUN npm run build

# ---- backend build ----
# The maven image already ships Maven; use it directly (no wrapper re-download).
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY docker/maven-settings.xml /workspace/maven-settings.xml
COPY pom.xml ./
COPY src/ src/
COPY --from=web /web/dist/ src/main/resources/static/

RUN --mount=type=cache,target=/root/.m2/repository \
    mvn -B -s /workspace/maven-settings.xml -Dmaven.test.skip=true package

# ---- runtime ----
FROM eclipse-temurin:21-jre AS runtime
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system app \
    && useradd --system --gid app --home /app app

WORKDIR /app
COPY --from=build /workspace/target/xucheng-1.0.0.jar app.jar

# Give the non-root runtime user a writable data directory for uploaded files.
RUN mkdir -p /app/data/files && chown -R app:app /app

USER app
EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"

HEALTHCHECK --interval=15s --timeout=5s --start-period=40s --retries=5 \
    CMD curl -fsS http://localhost:8080/actuator/health || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]