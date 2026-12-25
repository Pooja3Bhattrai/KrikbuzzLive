# Build with the full JDK, run with only what is needed.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src src
RUN mvn -q -B package -DskipTests

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
USER app
WORKDIR /app
COPY --from=build /app/target/krikbuzz-backend.jar app.jar
EXPOSE 8080
# The database is part of readiness, so a container without one does not receive traffic.
HEALTHCHECK --interval=10s --timeout=4s --start-period=60s --retries=5 \
  CMD wget -qO- "http://127.0.0.1:${PORT:-8080}/actuator/health/readiness" || exit 1
# exec form: Java receives the stop signal itself and closes WebSockets politely.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-jar", "app.jar"]
