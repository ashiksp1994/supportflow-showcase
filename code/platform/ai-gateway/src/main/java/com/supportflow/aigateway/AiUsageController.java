package com.supportflow.aigateway;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** AI-6. HTTP for a generic module lives in the app: only the app knows which role may see spend. */
@RestController
class AiUsageController {

    private final AiGateway ai;

    AiUsageController(AiGateway ai) {
        this.ai = ai;
    }

    @GetMapping("/api/ai/usage")
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    AiGateway.MonthUsage getAiUsage() {
        return ai.thisMonth();
    }
}
