plugins {
    id("supportflow.java-conventions")
    alias(libs.plugins.spring.boot)
}

apply(from = "../service.gradle.kts")

dependencies {
    implementation(project(":support:tickets"))
    implementation(project(":support:sla"))
    implementation(project(":support:assist"))
    implementation(project(":support:reporting"))
    implementation(project(":platform:audit"))
    implementation(project(":platform:approvals"))
    implementation(project(":platform:ai-gateway"))
    implementation(project(":platform:notifications"))
    implementation(project(":platform:files"))
    implementation(project(":platform:directory"))
    implementation(platform(libs.spring.ai.bom))
    // Any OpenAI-compatible API: Groq by default (see application.yml), or Ollama, vLLM, OpenAI itself.
    implementation("org.springframework.ai:spring-ai-starter-model-openai")
}
