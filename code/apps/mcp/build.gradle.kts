plugins {
    id("supportflow.java-conventions")
    alias(libs.plugins.spring.boot)
}

// The MCP server for AI assistants (Phase 19). No database and no platform:web (that brings JPA): it only calls the
// API as the signed-in person (platform/mcp).
dependencies {
    implementation(project(":platform:mcp"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-opentelemetry")

    testImplementation(project(":platform:testing"))
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
}

// The observability settings every Java service shares (platform/web), without depending on platform/web.
tasks.processResources {
    from("../../platform/web/src/main/resources/supportflow-observability.yml")
}

tasks.named<JavaExec>("bootTestRun") {
    jvmArgs("-Xms32m", "-Xmx160m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-XX:ReservedCodeCacheSize=48m", "-Xss512k")
}
