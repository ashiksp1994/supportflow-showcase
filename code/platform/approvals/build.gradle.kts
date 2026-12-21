plugins {
    id("supportflow.platform-module")
}

// Generic: "this needs someone's OK first". Knows nothing about tickets or AI; the module that asks (assist)
// decides what a kind means and what happens once a request is approved.
dependencies {
    api(project(":platform:tenancy"))
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework:spring-web") // ResponseStatusException: 404 / 409
}
