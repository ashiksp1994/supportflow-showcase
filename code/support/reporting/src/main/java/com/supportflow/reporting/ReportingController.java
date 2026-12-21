package com.supportflow.reporting;

import com.supportflow.web.CurrentUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ReportingController {

    private final Dashboard dashboard;

    ReportingController(Dashboard dashboard) {
        this.dashboard = dashboard;
    }

    /** RP-1. Numbers trail the events by a moment (they arrive through Kafka). */
    @GetMapping("/api/reports/dashboard")
    @PreAuthorize("hasAnyRole('SUPERVISOR', 'TENANT_ADMIN')")
    Dashboard.View dashboard(@AuthenticationPrincipal CurrentUser user) {
        return dashboard.view(user.tenantId());
    }
}
