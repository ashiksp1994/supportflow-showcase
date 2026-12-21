plugins {
    id("supportflow.platform-module")
}

// Test helpers shared by the services' tests and system-tests (testImplementation only; never in a service jar).
dependencies {
    api("org.springframework.boot:spring-boot-starter-test")
    api("org.springframework.boot:spring-boot-testcontainers")
    api("org.testcontainers:testcontainers-postgresql")
    api("org.testcontainers:testcontainers-kafka")
    api("org.awaitility:awaitility")
    implementation(platform(libs.spring.ai.bom))
    implementation("org.springframework.ai:spring-ai-model")
}
