# Build stage
FROM eclipse-temurin:17-jdk-alpine AS builder
ARG MODULE
WORKDIR /app
COPY . .
RUN ./mvnw clean package -DskipTests -pl ${MODULE} -am

# Runtime stage
FROM eclipse-temurin:17-jre-alpine
ARG MODULE
WORKDIR /app
COPY --from=builder /app/${MODULE}/target/*-exec.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
