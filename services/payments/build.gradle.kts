plugins {
    java
    id("org.springframework.boot") version "3.5.16"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "dev.vintem"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // Traces: Micrometer Observation → OpenTelemetry → OTLP (Tempo in compose). Metrics: Prometheus scrape.
    implementation("io.micrometer:micrometer-tracing-bridge-otel")
    implementation("io.opentelemetry:opentelemetry-exporter-otlp")
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    implementation(project(":libs:pix"))
    implementation(project(":libs:reliability"))
    implementation("org.springframework.kafka:spring-kafka")
    // OpenAPI document generated from the controllers (no Swagger UI); see ADR 0016.
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-api:2.8.17")
    // BCrypt for dashboard user passwords only; no Spring Security filter chain (ADR 0021).
    implementation("org.springframework.security:spring-security-crypto")
    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:postgresql")
    testImplementation("org.testcontainers:kafka")
    testImplementation("io.opentelemetry:opentelemetry-sdk-testing")
    // Integration tests run the real ledger in the same JVM instead of a stub.
    testImplementation(project(":services:ledger"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val openApiFile = rootProject.layout.projectDirectory.file("docs/openapi/payments.json").asFile

tasks.test {
    useJUnitPlatform()
    // OpenApiDriftTest compares the served document with this committed copy.
    systemProperty("vintem.openapi.file", openApiFile.absolutePath)
    inputs.files(openApiFile).withPropertyName("openApiDocument")
}

// Rewrites docs/openapi/payments.json from the running app; commit the result (ADR 0016).
tasks.register<Test>("updateOpenApi") {
    description = "Writes the served OpenAPI document to docs/openapi/payments.json."
    group = "documentation"
    useJUnitPlatform()
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter { includeTestsMatching("dev.vintem.payments.OpenApiDriftTest") }
    systemProperty("vintem.openapi.file", openApiFile.absolutePath)
    systemProperty("vintem.openapi.update", "true")
    outputs.upToDateWhen { false }
}

tasks.jar {
    enabled = false
}

tasks.bootJar {
    archiveFileName = "payments.jar"
}
