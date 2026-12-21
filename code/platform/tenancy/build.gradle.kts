plugins {
    id("supportflow.platform-module")
}

dependencies {
    api("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework:spring-web") // ResponseStatusException for 400/409
}
