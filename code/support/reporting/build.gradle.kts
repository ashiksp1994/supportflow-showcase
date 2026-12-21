plugins {
    id("supportflow.platform-module")
}

// RP-1: the supervisor dashboard. Fed only by Kafka events (its own read model), never by the ticket tables,
// so it could move to its own service without changes.
dependencies {
    api(project(":platform:web"))
    implementation(project(":platform:directory"))                  // agent names
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-jackson")
    implementation("org.springframework.kafka:spring-kafka")
}
