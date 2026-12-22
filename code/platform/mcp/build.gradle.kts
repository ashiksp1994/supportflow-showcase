plugins {
    id("supportflow.platform-module")
}

// Phase 19: the MCP server for AI assistants. No database of its own: every tool calls the existing API as the
// signed-in person (with an exchanged token), so the API's own permission checks apply unchanged.
dependencies {
    api(platform(libs.spring.ai.bom))
    api("org.springframework.ai:spring-ai-starter-mcp-server-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-restclient")
    implementation("org.springframework.boot:spring-boot-starter-kafka")
    implementation("org.springframework.boot:spring-boot-starter-jackson")
}
