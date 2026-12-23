plugins {
    id("supportflow.platform-module")
}

// The Identity service's domain: tenants, users, login, tokens, signing keys.
dependencies {
    implementation(libs.shedlock.spring)   // retention job: one instance runs it
    api(project(":platform:web"))
    implementation(project(":platform:events"))
    implementation(project(":platform:notifications"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-client") // ON-5: Google / Microsoft sign-in
    implementation("org.springframework.security:spring-security-oauth2-authorization-server") // Phase 19: AI assistants (MCP)
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
}
