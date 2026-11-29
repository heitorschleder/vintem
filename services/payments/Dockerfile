# Build context: repository root (see compose.yaml).
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle.kts ./
COPY gradle gradle
RUN ./gradlew --version --no-daemon
# settings.gradle.kts includes every module, so Gradle needs all of them to configure the build.
COPY libs libs
COPY services services
RUN ./gradlew :services:payments:bootJar --no-daemon -x test

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 payments
USER payments
WORKDIR /app
COPY --from=build /src/services/payments/build/libs/payments.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
