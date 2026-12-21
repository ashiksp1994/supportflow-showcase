plugins {
    id("supportflow.java-conventions")
    alias(libs.plugins.spring.boot)
}

apply(from = "../service.gradle.kts")

dependencies {
    implementation(project(":support:conversation"))
    implementation(project(":platform:directory"))
}
