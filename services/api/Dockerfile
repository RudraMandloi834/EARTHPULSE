# ==============================================================================
# EARTHPULSE Backend API Dockerfile (Render Free / Cloud Container Ready)
# Multi-stage Java 21 non-root build tuned for 512MB free-tier containers
# ==============================================================================

FROM eclipse-temurin:21-jdk-jammy AS builder

WORKDIR /build

COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline

COPY src src
RUN ./mvnw -B -DskipTests package

FROM eclipse-temurin:21-jre-jammy AS runner

WORKDIR /app

RUN groupadd -r earthpulse && useradd -r -g earthpulse -u 1001 earthpulse \
    && apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && chown -R earthpulse:earthpulse /app

COPY --from=builder --chown=earthpulse:earthpulse /build/target/earthpulse-api-*.jar /app/earthpulse-api.jar

USER earthpulse

ENV SPRING_PROFILES_ACTIVE=prod
ENV PORT=8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:InitialRAMPercentage=45.0 -XX:+UseSerialGC -Djava.security.egd=file:/dev/./urandom"

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=3 \
    CMD curl -fsS http://localhost:${PORT}/api/v1/health/ready || exit 1

ENTRYPOINT ["java", "-jar", "/app/earthpulse-api.jar"]
