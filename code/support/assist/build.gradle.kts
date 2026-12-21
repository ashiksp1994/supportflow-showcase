plugins {
    id("supportflow.platform-module")
}

dependencies {
    api(project(":support:tickets"))
    implementation(project(":platform:audit"))   // RP-2: draft and action decisions
    implementation(project(":platform:approvals")) // AP-2, AP-3
    implementation(project(":platform:events"))    // AiActionApplied -> Kafka
    api(project(":platform:ai-gateway"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.modulith:spring-modulith-events-api") // @ApplicationModuleListener
    implementation("org.springframework.kafka:spring-kafka")                   // @KafkaListener for supportflow.ai
    implementation("org.springframework.boot:spring-boot-starter-validation")
}
