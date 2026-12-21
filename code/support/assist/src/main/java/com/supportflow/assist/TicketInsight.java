package com.supportflow.assist;

import com.supportflow.tickets.TicketPriority;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/** What the AI suggested for a new ticket (AI-3, AI-4). One per ticket; never changes the ticket itself. */
@Entity
@Immutable
@Table(name = "ticket_insights")
class TicketInsight {

    @Id
    private UUID ticketId;

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private String summary;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TicketCategory category;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TicketPriority suggestedPriority;

    @Column(nullable = false)
    private String reason;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    protected TicketInsight() {
    }

    TicketInsight(UUID ticketId, AssistService.Triage triage) {
        this.ticketId = ticketId;
        this.summary = triage.summary();
        this.category = triage.category();
        this.suggestedPriority = triage.priority();
        this.reason = triage.reason();
    }

    AssistService.InsightView toView() {
        return new AssistService.InsightView(ticketId, summary, category, suggestedPriority, reason, createdAt);
    }
}
