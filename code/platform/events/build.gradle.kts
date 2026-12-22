plugins {
    id("supportflow.platform-module")
}

// Reliable events for every service: outbox (Modulith's event_publication table), retries, copies to Kafka.
dependencies {
    api("org.springframework.modulith:spring-modulith-starter-core")
    api("org.springframework.modulith:spring-modulith-starter-jdbc")
    api("org.springframework.boot:spring-boot-starter-kafka")
    implementation("org.springframework.boot:spring-boot-starter-jackson")
    implementation("org.springframework.modulith:spring-modulith-events-kafka")
    implementation(libs.shedlock.spring)
    implementation(libs.shedlock.jdbc)
    implementation("io.micrometer:context-propagation")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")   // OpsController (OP-1)
    implementation("org.springframework.boot:spring-boot-starter-security")   // async listeners keep the trace (see EventsConfiguration)
}
