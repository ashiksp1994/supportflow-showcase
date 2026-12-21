plugins {
    id("supportflow.java-conventions")
    alias(libs.plugins.spring.boot)
}

apply(from = "../service.gradle.kts")

dependencies {
    implementation(project(":platform:identity"))
    implementation(project(":platform:notifications"))
}
