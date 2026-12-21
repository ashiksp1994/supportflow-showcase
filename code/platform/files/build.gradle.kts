plugins {
    id("supportflow.platform-module")
}

dependencies {
    api(project(":platform:tenancy"))
    implementation("org.springframework:spring-web") // ResponseStatusException
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation(platform(libs.aws.bom))
    implementation("software.amazon.awssdk:s3") {
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client") // async client unused
    }
}
