// Shared by every Java service in apps/ (applied after the Spring Boot plugin): what each one needs to run.
dependencies {
    "implementation"(project(":platform:web"))
    "implementation"(project(":platform:events"))
    "implementation"("org.springframework.boot:spring-boot-starter-webmvc")
    "implementation"("org.springframework.boot:spring-boot-starter-actuator")
    // Traces, metrics and logs as OpenTelemetry (OTLP). Exports only when an endpoint is configured (compose profile "observability").
    "implementation"("org.springframework.boot:spring-boot-starter-opentelemetry")
    // a span per SQL statement (applied scripts have no type-safe "libs", so the catalog is read by name)
    "implementation"(project.extensions.getByType<VersionCatalogsExtension>().named("libs").findLibrary("datasource-micrometer").get())
    "implementation"("org.springframework.boot:spring-boot-starter-data-jpa")
    "implementation"("org.springframework.boot:spring-boot-starter-flyway")
    "runtimeOnly"("org.flywaydb:flyway-database-postgresql")
    "runtimeOnly"("org.postgresql:postgresql")

    "testImplementation"(project(":platform:testing"))
    "testImplementation"("org.springframework.boot:spring-boot-starter-webmvc-test")
}

// Dev run on a small machine; same flags as the containers in compose.yaml (measured in 7c, README "Memory").
tasks.named<JavaExec>("bootTestRun") {
    jvmArgs(
        "-Xms64m", "-Xmx256m",
        "-XX:+UseSerialGC", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=30",
        "-XX:TieredStopAtLevel=1", "-XX:ReservedCodeCacheSize=64m", "-Xss512k",
    )
}
