# ---- Build stage ----
FROM eclipse-temurin:21-jdk-alpine AS builder
WORKDIR /build

# Copy the repository so the module POM and sources are available
COPY . .

RUN apk add --no-cache maven && \
    mvn -f ui-service/pom.xml \
        -DskipTests --no-transfer-progress package

# ---- Runtime stage ----
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S appgroup && adduser -S appuser -G appgroup
USER appuser

COPY --from=builder /build/ui-service/target/ui-service-*.jar app.jar

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
