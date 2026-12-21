plugins {
    id("supportflow.platform-module")
}

// A local, read-only copy of Identity's users, for services that show names or email people.
dependencies {
    api(project(":platform:web")) // Role
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.kafka:spring-kafka")
    implementation("org.springframework.boot:spring-boot-starter-jackson")
}
