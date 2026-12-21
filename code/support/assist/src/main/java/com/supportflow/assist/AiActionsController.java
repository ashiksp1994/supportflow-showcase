package com.supportflow.assist;

import com.supportflow.approvals.ApprovalMode;
import com.supportflow.web.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/** AI-4 summary, AP-1 proposals (staff), AP-2 approvals (supervisors), AP-3 policy (ticket admin). */
@RestController
class AiActionsController {

    private final AiActions actions;

    AiActionsController(AiActions actions) {
        this.actions = actions;
    }

    record ApprovalDecision(boolean approve, @Nullable @Size(max = 500) String note) {
    }

    record ActionPolicyChange(@NotNull ApprovalMode mode) {
    }

    /** 404 until the AI has analysed a customer message on this ticket (or when AI is off). */
    @GetMapping("/api/tickets/{ticketId}/analysis")
    @PreAuthorize("hasAnyRole('AGENT', 'SUPERVISOR', 'TENANT_ADMIN')")
    AiActions.AnalysisView getTicketAnalysis(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID ticketId) {
        return actions.latest(user, ticketId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No AI analysis yet"));
    }

    @PostMapping("/api/tickets/{ticketId}/ai-actions/{actionId}/apply")
    @PreAuthorize("hasAnyRole('AGENT', 'SUPERVISOR', 'TENANT_ADMIN')")
    AiActions.ActionView applyAiAction(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID ticketId, @PathVariable UUID actionId) {
        return actions.apply(user, ticketId, actionId);
    }

    @PostMapping("/api/tickets/{ticketId}/ai-actions/{actionId}/dismiss")
    @PreAuthorize("hasAnyRole('AGENT', 'SUPERVISOR', 'TENANT_ADMIN')")
    AiActions.ActionView dismissAiAction(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID ticketId, @PathVariable UUID actionId) {
        return actions.dismiss(user, ticketId, actionId);
    }

    /** pending=true: the queue to decide; false: the 50 most recent decisions. */
    @GetMapping("/api/approvals")
    @PreAuthorize("hasAnyRole('SUPERVISOR', 'TENANT_ADMIN')")
    List<AiActions.ApprovalView> listApprovals(@RequestParam(defaultValue = "true") boolean pending) {
        return actions.approvals(pending);
    }

    @PostMapping("/api/approvals/{approvalId}/decision")
    @PreAuthorize("hasAnyRole('SUPERVISOR', 'TENANT_ADMIN')")
    AiActions.ApprovalView decideApproval(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID approvalId,
                                          @Valid @RequestBody ApprovalDecision body) {
        return actions.decide(user, approvalId, body.approve(), body.note());
    }

    @GetMapping("/api/settings/ai-actions")
    @PreAuthorize("hasAnyRole('SUPERVISOR', 'TENANT_ADMIN')")
    List<AiActions.ActionPolicyView> getAiActionPolicies() {
        return actions.policies();
    }

    @PutMapping("/api/settings/ai-actions/{type}")
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    List<AiActions.ActionPolicyView> setAiActionPolicy(@AuthenticationPrincipal CurrentUser user, @PathVariable AiActionType type,
                                                 @Valid @RequestBody ActionPolicyChange body) {
        return actions.setPolicy(user, type, body.mode());
    }
}
