plugins {
    id("supportflow.platform-module")
}

dependencies {
    api(project(":support:tickets")) // its events and enums, and findRef for alerts
    implementation(project(":platform:events"))   // EventRoute: outcomes to Kafka
    implementation(project(":platform:notifications"))
    implementation(project(":platform:audit"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("io.micrometer:micrometer-core")   // business metrics (Grafana)
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.modulith:spring-modulith-events-api") // @ApplicationModuleListener
}
