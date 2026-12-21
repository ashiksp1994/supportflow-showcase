plugins {
    id("supportflow.platform-module")
}

// The Identity service's domain: tenants, users, login, tokens, signing keys.
dependencies {
    api(project(":platform:web"))
    implementation(project(":platform:events"))
    implementation(project(":platform:notifications"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
}
