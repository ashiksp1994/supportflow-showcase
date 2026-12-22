pluginManagement {
    includeBuild("build-logic")
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "supportflow"

// Services (deployable apps) are assembled from modules; each module belongs to exactly one service, except the
// platform libraries every service shares (tenancy, web, events, directory, notifications, files, testing).
include("apps:identity", "apps:ticket", "apps:conversation", "apps:mcp")
include("platform:tenancy", "platform:mcp", "platform:web", "platform:events", "platform:directory", "platform:identity", "platform:audit", "platform:approvals",
    "platform:notifications", "platform:files", "platform:ai-gateway", "platform:testing")
include("support:tickets", "support:sla", "support:assist", "support:conversation", "support:reporting")
// All services in one Spring context and one database, talking through a real Kafka: end-to-end tests.
include("system-tests")
