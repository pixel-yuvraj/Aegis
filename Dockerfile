# Stage 1: Build the Ktor backend server
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app

# Copy full repository source to satisfy Gradle subproject evaluation (:shared, :wire, :server, :androidApp)
COPY . .

# Grant execute permission to Gradle wrapper
RUN chmod +x gradlew

# Build the server distribution with low memory footprint for 1GB VPS
RUN ./gradlew :server:installDist --no-daemon -Dorg.gradle.jvmargs="-Xmx512m -XX:MaxMetaspaceSize=256m"

# Stage 2: Lightweight JRE runtime container
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Copy the built server distribution from stage 1
COPY --from=build /app/server/build/install/server /app
COPY --from=build /app/server/models /app/models

# Default environment port
ENV PORT=8080
EXPOSE 8080

# Run the Ktor server binary
CMD ["/app/bin/server"]
