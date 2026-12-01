// comporta-core, vendored as source (see VENDORED.md and docs/adr/0018).
plugins {
    `java-library`
    id("io.spring.dependency-management") version "1.1.7"
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

// Only the BOM's versions are used; the library itself has no Spring dependency.
dependencyManagement {
    imports {
        mavenBom("org.springframework.boot:spring-boot-dependencies:3.5.16")
    }
}

dependencies {
    api("io.lettuce:lettuce-core")
    implementation("org.slf4j:slf4j-api")
}
