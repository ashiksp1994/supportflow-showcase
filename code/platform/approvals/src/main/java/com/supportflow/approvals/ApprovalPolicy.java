package com.supportflow.approvals;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "approval_policies")
class ApprovalPolicy {

    @Id
    private UUID id;

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false, updatable = false)
    private String kind;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ApprovalMode mode;

    @Column(nullable = false)
    private UUID updatedBy;

    @Column(nullable = false)
    private Instant updatedAt;

    protected ApprovalPolicy() {
    }

    ApprovalPolicy(String kind, ApprovalMode mode, UUID by) {
        this.id = UUID.randomUUID();
        this.kind = kind;
        set(mode, by);
    }

    void set(ApprovalMode mode, UUID by) {
        this.mode = mode;
        this.updatedBy = by;
        this.updatedAt = Instant.now();
    }

    String kind() { return kind; }
    ApprovalMode mode() { return mode; }
}
