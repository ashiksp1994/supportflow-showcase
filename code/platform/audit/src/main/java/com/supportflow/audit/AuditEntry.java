package com.supportflow.audit;

import org.jspecify.annotations.Nullable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/** Append-only: @Immutable makes Hibernate ignore any change after insert. */
@Entity
@Immutable
@Table(name = "audit_entries")
class AuditEntry {

    @Id
    private UUID id = UUID.randomUUID();

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private Instant occurredAt;

    private @Nullable UUID actorId;

    @Column(nullable = false)
    private String action;

    private @Nullable String targetType;

    private @Nullable String targetId;

    private @Nullable String details;

    protected AuditEntry() {
    }

    AuditEntry(AuditRecord r) {
        this.occurredAt = r.occurredAt();
        this.actorId = r.actorId();
        this.action = r.action();
        this.targetType = r.targetType();
        this.targetId = r.targetId();
        this.details = r.details();
    }

    AuditRecord toRecord() {
        return new AuditRecord(occurredAt, actorId, action, targetType, targetId, details);
    }
}
