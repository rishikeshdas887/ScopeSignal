# syntax=docker/dockerfile:1

FROM maven:3.9.12-eclipse-temurin-21 AS build
WORKDIR /app

COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app

RUN useradd --system --create-home --home-dir /home/scopesignal scopesignal
COPY --from=build /app/target/scopesignal-backend-0.1.0.jar /app/scopesignal-backend.jar
RUN chown scopesignal:scopesignal /app/scopesignal-backend.jar
USER scopesignal

# Cloud Run sets PORT. APP_PORT remains useful for local runs.
ENV PORT=8081
EXPOSE 8081

# Keep heap bounded for a small Cloud Run instance.
ENTRYPOINT ["sh", "-c", "exec java -XX:MaxRAMPercentage=75.0 -Dserver.port=${PORT:-8081} -jar /app/scopesignal-backend.jar"]
