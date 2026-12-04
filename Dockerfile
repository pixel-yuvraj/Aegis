# Stage 1: Build the Ktor backend server
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app

# Ensure correct JAVA_HOME for eclipse-temurin
ENV JAVA_HOME=/opt/java/openjdk
ENV PATH="${JAVA_HOME}/bin:${PATH}"

# Copy gradle files and project configuration first for caching
COPY gradlew gradlew.bat settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle gradle
COPY wire wire
COPY server server

# Grant execute permission to Gradle wrapper
RUN chmod +x gradlew

# Build the server distribution forcing Gradle to use the container's installed JDK 21
RUN ./gradlew :server:installDist --no-daemon -Dorg.gradle.java.installations.paths=/opt/java/openjdk

# Stage 2: Lightweight JRE runtime container
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

ENV JAVA_HOME=/opt/java/openjdk
ENV PATH="${JAVA_HOME}/bin:${PATH}"

# Copy the built server distribution from stage 1
COPY --from=build /app/server/build/install/server /app

# Default environment port
ENV PORT=8080
EXPOSE 8080

# Run the Ktor server binary
CMD ["/app/bin/server"]
