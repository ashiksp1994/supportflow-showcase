package com.supportflow.assist;

import com.supportflow.approvals.ApprovalMode;

import java.util.Set;

/**
 * AP-1: the only actions the AI may propose (the Python side has the same list). Each needs code that carries it
 * out (AiActions.execute), which is why the list lives in code and not in settings. AP-3: the ticket admin picks a
 * mode per type among allowedModes.
 */
enum AiActionType {
    SET_PRIORITY("Change the priority", ApprovalMode.DIRECT, Set.of(ApprovalMode.values())),
    SET_PENDING("Wait for the customer (pending)", ApprovalMode.DIRECT, Set.of(ApprovalMode.values())),
    // A supervisor takes the ticket over: the one who approves it, so it can't run without one.
    ESCALATE("Escalate to a supervisor", ApprovalMode.APPROVAL, Set.of(ApprovalMode.APPROVAL, ApprovalMode.OFF)),
    // Costs money: approval by default. Only recorded and announced (webhook); there is no billing system here.
    SERVICE_CREDIT("Offer a service credit", ApprovalMode.APPROVAL, Set.of(ApprovalMode.values()));

    final String label;
    final ApprovalMode defaultMode;
    final Set<ApprovalMode> allowedModes;

    AiActionType(String label, ApprovalMode defaultMode, Set<ApprovalMode> allowedModes) {
        this.label = label;
        this.defaultMode = defaultMode;
        this.allowedModes = allowedModes;
    }

    /** The kind in the generic approvals module. */
    String approvalKind() {
        return "ai-action." + name();
    }
}
