FROM eclipse-temurin:25-jdk-alpine AS builder
WORKDIR /workspace
COPY pom.xml .
COPY mvnw .
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw -B -DskipTests dependency:go-offline
COPY src src
RUN ./mvnw -B -DskipTests clean package

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
RUN addgroup -S cazka && adduser -S cazka -G cazka
COPY --from=builder /workspace/target/core-service-*.jar app.jar
USER cazka
EXPOSE 8086
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
