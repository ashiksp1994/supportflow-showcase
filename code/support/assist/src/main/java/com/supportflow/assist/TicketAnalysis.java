package com.supportflow.assist;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.TenantId;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/** AI-4: what the AI made of the ticket after one customer message. The newest one is shown. */
@Entity
@Immutable
@Table(name = "ticket_analyses")
class TicketAnalysis {

    @Id
    private UUID id;

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private UUID ticketId;

    @Column(nullable = false)
    private UUID triggerId;

    @Column(nullable = false)
    private String summary;

    private @Nullable String model;

    @Column(nullable = false)
    private Instant createdAt;

    protected TicketAnalysis() {
    }

    TicketAnalysis(UUID ticketId, UUID triggerId, String summary, @Nullable String model) {
        this.id = UUID.randomUUID();
        this.ticketId = ticketId;
        this.triggerId = triggerId;
        this.summary = summary;
        this.model = model;
        this.createdAt = Instant.now();
    }

    UUID id() { return id; }
    String summary() { return summary; }
    Instant createdAt() { return createdAt; }
}
