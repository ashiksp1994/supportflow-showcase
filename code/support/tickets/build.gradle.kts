plugins {
    id("supportflow.platform-module") // same library setup; "product" vs "platform" is about reuse, not build mechanics
}

// The Ticket service's core domain: tickets, their status, priority, assignee and attachments.
dependencies {
    implementation(libs.shedlock.spring)   // retention job: one instance runs it
    api(project(":platform:web"))
    api(project(":platform:files"))
    api(project(":platform:directory"))
    implementation(project(":platform:events"))
    implementation(project(":platform:notifications"))
    implementation(project(":platform:audit"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("io.micrometer:micrometer-core")   // business metrics (Grafana)
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
}
