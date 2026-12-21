package com.supportflow.approvals;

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

@Entity
@Table(name = "approval_requests")
class ApprovalRequest {

    @Id
    private UUID id;

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false, updatable = false)
    private String kind;

    @Column(nullable = false, updatable = false)
    private UUID subjectId;

    @Column(nullable = false, updatable = false)
    private String description;

    @Column(nullable = false, updatable = false)
    private UUID requestedBy;

    @Column(nullable = false, updatable = false)
    private Instant requestedAt;

    // Changed only by the conditional UPDATE in ApprovalRequestRepository.decide: no setters here on purpose.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Approvals.Status status;

    private @Nullable UUID decidedBy;

    private @Nullable Instant decidedAt;

    private @Nullable String note;

    protected ApprovalRequest() {
    }

    ApprovalRequest(String kind, UUID subjectId, String description, UUID requestedBy) {
        this.id = UUID.randomUUID();
        this.kind = kind;
        this.subjectId = subjectId;
        this.description = description;
        this.requestedBy = requestedBy;
        this.requestedAt = Instant.now();
        this.status = Approvals.Status.PENDING;
    }

    Approvals.Request toView() {
        return new Approvals.Request(id, kind, subjectId, description, requestedBy, requestedAt, status, decidedBy, decidedAt, note);
    }

    UUID id() { return id; }
}
