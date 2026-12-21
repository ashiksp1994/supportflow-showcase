plugins {
    id("supportflow.platform-module")
}

// What every HTTP service needs: verify access tokens, bind the caller's tenant, error format, API docs, request ids.
dependencies {
    api(project(":platform:tenancy"))
    api("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation(libs.springdoc.webmvc.ui)
    // Observability: used when the app has spring-boot-starter-opentelemetry (every app in apps/ does)
    compileOnly("org.springframework.boot:spring-boot-starter-opentelemetry")
    implementation(libs.otel.logback.appender)
}
