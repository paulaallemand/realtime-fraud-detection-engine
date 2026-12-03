
FROM eclipse-temurin:21.0.13_9-jdk AS build
WORKDIR /src
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN ./mvnw -q -B dependency:go-offline
COPY src/ src/
RUN ./mvnw -q -B -DskipTests package

FROM eclipse-temurin:21.0.13_9-jre
WORKDIR /app
RUN useradd --system --uid 10001 motor
USER motor
COPY --from=build /src/target/motor-deteccao-fraude-*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
