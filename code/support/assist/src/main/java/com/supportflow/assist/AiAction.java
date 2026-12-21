package com.supportflow.assist;

import com.supportflow.tickets.TicketPriority;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.TenantId;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/**
 * AP-1: one action the AI proposed. Moves only forward:
 * <pre>
 * PROPOSED ─apply─▶ APPLIED                       (mode DIRECT, or applied by a supervisor)
 *    │      └────▶ WAITING_APPROVAL ─▶ APPLIED | REJECTED
 *    └─dismiss─▶ DISMISSED
 * </pre>
 * Changes happen while the row is locked (AiActionRepository.lock), so two clicks can't both apply it.
 */
@Entity
@Table(name = "ai_actions")
class AiAction {

    enum Status { PROPOSED, WAITING_APPROVAL, APPLIED, REJECTED, DISMISSED }

    @Id
    private UUID id;

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false, updatable = false)
    private UUID ticketId;

    @Column(nullable = false, updatable = false)
    private UUID analysisId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private AiActionType type;

    @Enumerated(EnumType.STRING)
    @Column(updatable = false)
    private @Nullable TicketPriority priority;

    @Column(updatable = false)
    private @Nullable Integer percent;

    @Column(nullable = false, updatable = false)
    private String reason;

    @Column(nullable = false, updatable = false)
    private String citations;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    private @Nullable UUID appliedBy;
    private @Nullable UUID approvalId;
    private @Nullable UUID decidedBy;
    private @Nullable Instant decidedAt;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected AiAction() {
    }

    AiAction(UUID ticketId, UUID analysisId, AiActionType type, @Nullable TicketPriority priority, @Nullable Integer percent,
             String reason, String citationsJson) {
        this.id = UUID.randomUUID();
        this.ticketId = ticketId;
        this.analysisId = analysisId;
        this.type = type;
        this.priority = priority;
        this.percent = percent;
        this.reason = reason;
        this.citations = citationsJson;
        this.status = Status.PROPOSED;
        this.createdAt = Instant.now();
    }

    void applied(UUID by, @Nullable UUID approver) {
        if (status == Status.PROPOSED) appliedBy = by;
        status = Status.APPLIED;
        decidedBy = approver != null ? approver : by;
        decidedAt = Instant.now();
    }

    void waitFor(UUID approval, UUID by) {
        status = Status.WAITING_APPROVAL;
        appliedBy = by;
        approvalId = approval;
    }

    void closed(Status final_, UUID by) {
        status = final_;
        decidedBy = by;
        decidedAt = Instant.now();
    }

    UUID id() { return id; }
    UUID ticketId() { return ticketId; }
    UUID analysisId() { return analysisId; }
    AiActionType type() { return type; }
    @Nullable TicketPriority priority() { return priority; }
    @Nullable Integer percent() { return percent; }
    String reason() { return reason; }
    String citations() { return citations; }
    Status status() { return status; }
    @Nullable UUID appliedBy() { return appliedBy; }
    @Nullable UUID approvalId() { return approvalId; }
    @Nullable UUID decidedBy() { return decidedBy; }
    @Nullable Instant decidedAt() { return decidedAt; }
    Instant createdAt() { return createdAt; }
}
