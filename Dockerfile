# Build stage — Eclipse Temurin 21 JDK + Maven Wrapper
FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace

COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY src src

RUN chmod +x mvnw \
  && ./mvnw -DskipTests package

# Run stage — Eclipse Temurin 21 JRE
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

COPY --from=build /workspace/target/middleware-meta-elevenlabs-0.1.0-SNAPSHOT.jar app.jar

EXPOSE 8080

# Spring Boot reads server.port from ${PORT:8080}; shell form ensures PORT expands if set by Render.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar --server.port=${PORT:-8080}"]
