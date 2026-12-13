# ---- build stage ----
FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /app

# Download dependencies first so they are cached in their own layer.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B clean package -DskipTests

# ---- run stage ----
FROM eclipse-temurin:21-jre

WORKDIR /app

# Run as a non-root user.
RUN useradd --system --uid 1001 appuser

COPY --from=build /app/target/application.jar app.jar

USER appuser

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
