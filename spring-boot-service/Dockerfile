FROM maven:3.9.9-eclipse-temurin-21 AS builder
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B -ntp clean package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd --system app && useradd --system --gid app app
COPY --from=builder /app/target/healthcare-platform-*.jar app.jar
USER app
EXPOSE 8080 8081
ENTRYPOINT ["java","-jar","app.jar"]
