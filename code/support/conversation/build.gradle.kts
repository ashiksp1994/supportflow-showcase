plugins {
    id("supportflow.platform-module")
}

// The Conversation service's domain: the message thread of each ticket.
dependencies {
    api(project(":platform:web"))
    implementation(project(":platform:directory"))
    implementation(project(":platform:events"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
}
