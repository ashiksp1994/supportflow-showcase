plugins {
    id("supportflow.platform-module")
}

dependencies {
    api(platform(libs.spring.ai.bom))
    api(project(":platform:tenancy"))
    // Provider-neutral ChatClient only; the app picks the provider (e.g. the OpenAI starter pointed at Groq).
    api("org.springframework.ai:spring-ai-client-chat")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")    // AiUsageController
    implementation("org.springframework.boot:spring-boot-starter-security")
}
