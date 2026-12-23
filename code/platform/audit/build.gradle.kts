plugins {
    id("supportflow.platform-module")
}

dependencies {
    implementation(libs.shedlock.spring)   // retention job: one instance runs it
    api(project(":platform:tenancy"))
    implementation(project(":platform:directory"))                    // actor names on the audit page
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.kafka:spring-kafka")           // Identity's events arrive on supportflow.identity
    implementation("org.springframework.boot:spring-boot-starter-jackson")
}
