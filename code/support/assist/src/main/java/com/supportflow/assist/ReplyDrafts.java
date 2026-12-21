package com.supportflow.assist;

import com.supportflow.audit.AuditLog;
import com.supportflow.audit.AuditRecord;
import com.supportflow.aigateway.AiGateway;
import com.supportflow.assist.ReplyDraft.Outcome;
import com.supportflow.assist.ReplyDraft.Status;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** AI-2: stores drafts arriving from the AI Intelligence service and records what agents did with them. */
@Service
class ReplyDrafts {

    static final String FEATURE = "reply-draft";

    /** The ReplyDraftSuggested event on supportflow.ai (contract: docs/events.md). */
    record DraftSuggested(UUID tenantId, UUID ticketId, UUID triggerId, Outcome outcome, @Nullable String reply,
                          List<Citation> citations, @Nullable String model, long inputTokens, long outputTokens) {
    }

    record Citation(int n, UUID articleId, String title, @Nullable String heading) {
    }

    record DraftView(UUID id, UUID ticketId, UUID triggerId, Outcome outcome, @Nullable String reply,
                     List<Citation> citations, Status status, Instant createdAt) {
    }

    private final ReplyDraftRepository drafts;
    private final AiGateway ai;
    private final JsonMapper json;

    private final AuditLog audit;

    ReplyDrafts(ReplyDraftRepository drafts, AiGateway ai, JsonMapper json, AuditLog audit) {
        this.audit = audit;
        this.drafts = drafts;
        this.ai = ai;
        this.json = json;
    }

    /** Call inside TenantContext. Idempotent: Kafka may deliver the same draft twice. */
    @Transactional
    void save(DraftSuggested e) {
        if (drafts.existsByTicketIdAndTriggerId(e.ticketId(), e.triggerId())) {
            return;
        }
        drafts.save(new ReplyDraft(e.ticketId(), e.triggerId(), e.outcome(), e.reply(),
                json.writeValueAsString(e.citations()), e.model()));
        if (e.model() != null) { // the model was called: count its tokens with the rest of the tenant's AI usage
            ai.recordUsage(FEATURE, e.model(), e.inputTokens(), e.outputTokens());
        }
    }

    @Transactional(readOnly = true)
    Optional<DraftView> latest(UUID ticketId) {
        return drafts.findFirstByTicketIdOrderByCreatedAtDesc(ticketId).map(this::view);
    }

    @Transactional
    DraftView decide(UUID ticketId, UUID draftId, Status decision, UUID agentId) {
        ReplyDraft draft = drafts.findById(draftId).filter(d -> d.ticketId().equals(ticketId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such draft"));
        if (!draft.decide(decision, agentId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This draft was already " + draft.status().name().toLowerCase());
        }
        // RP-2 "approvals": a person decided on an AI suggestion
        audit.record(AuditRecord.of(agentId, "ai.draft." + decision.name().toLowerCase(), "ticket", ticketId, "draft " + draftId));
        return view(draft);
    }

    private DraftView view(ReplyDraft d) {
        List<Citation> citations = json.readValue(d.citations(), new TypeReference<>() {
        });
        return new DraftView(d.id(), d.ticketId(), d.triggerId(), d.outcome(), d.reply(), citations, d.status(), d.createdAt());
    }
}
