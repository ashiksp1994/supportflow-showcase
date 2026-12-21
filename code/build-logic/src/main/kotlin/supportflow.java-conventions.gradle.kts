// Applied by every Java module: same JDK, same BOMs, same test setup.
plugins {
    java
}

val libs = the<VersionCatalogsExtension>().named("libs")

java {
    toolchain { languageVersion = JavaLanguageVersion.of(25) }
}

repositories {
    mavenCentral()
}

dependencies {
    // BOMs pin versions of every Spring/Testcontainers/etc. artifact, so modules declare deps without versions.
    implementation(platform(libs.findLibrary("spring-boot-bom").get()))
    implementation(platform(libs.findLibrary("spring-modulith-bom").get()))
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-parameters")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
