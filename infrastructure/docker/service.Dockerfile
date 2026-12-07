# One image definition for every Spring Boot service; the build argument names the module.
#
# The jar is built by Maven first (`mvn -DskipTests package`), so the image stays reproducible and the build
# context only has to contain the repository root. Build it with:
#   docker build -f infrastructure/docker/service.Dockerfile \
#     --build-arg SERVICE=transaction-service -t finflow/transaction-service:0.1.0-SNAPSHOT .
FROM eclipse-temurin:21-jre-alpine

ARG SERVICE
ARG VERSION=0.1.0-SNAPSHOT
ENV SERVICE_NAME=${SERVICE}

WORKDIR /app

# Run as a non-root user; nothing in the image needs write access to the filesystem.
RUN addgroup -S finflow && adduser -S finflow -G finflow

COPY --chown=finflow:finflow services/${SERVICE}/target/${SERVICE}-${VERSION}.jar /app/app.jar

USER finflow

# The container limit is the JVM's memory limit, not the host's.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/app.jar"]

# Health is checked by the caller: docker-compose uses /actuator/health, Kubernetes uses a probe.
EXPOSE 8080
