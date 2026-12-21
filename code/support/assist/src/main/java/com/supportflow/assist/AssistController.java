package com.supportflow.assist;

import com.supportflow.web.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/** Staff only: customers never see AI suggestions about their own ticket. */
@RestController
@PreAuthorize("hasAnyRole('AGENT', 'SUPERVISOR', 'TENANT_ADMIN')")
class AssistController {

    private final AssistService assist;
    private final ReplyDrafts drafts;

    AssistController(AssistService assist, ReplyDrafts drafts) {
        this.assist = assist;
        this.drafts = drafts;
    }

    /** USED = the agent took the draft into the reply box (they still edit and send it themselves). */
    record DraftDecision(@NotNull ReplyDraft.Status decision) {
    }

    /** 404 until the AI has answered (it runs right after the ticket is created), or when AI is off. */
    @GetMapping("/api/tickets/{ticketId}/insight")
    AssistService.InsightView getTicketInsight(@PathVariable UUID ticketId) {
        return assist.insight(ticketId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No AI insight yet"));
    }

    /** AI-2: the newest suggested reply for this ticket. 404 until the AI Intelligence service has answered. */
    @GetMapping("/api/tickets/{ticketId}/reply-draft")
    ReplyDrafts.DraftView getReplyDraft(@PathVariable UUID ticketId) {
        return drafts.latest(ticketId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No reply draft yet"));
    }

    @PostMapping("/api/tickets/{ticketId}/reply-draft/{draftId}/decision")
    ReplyDrafts.DraftView decideReplyDraft(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID ticketId,
                                           @PathVariable UUID draftId, @Valid @RequestBody DraftDecision body) {
        return drafts.decide(ticketId, draftId, body.decision(), user.id());
    }
}
