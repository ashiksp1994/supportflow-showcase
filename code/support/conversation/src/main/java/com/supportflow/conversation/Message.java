package com.supportflow.conversation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/** One entry in a ticket's conversation. Internal notes are staff-only and never reach the customer. */
@Entity
@Immutable
@Table(name = "messages")
class Message {

    @Id
    private UUID id = UUID.randomUUID();

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private UUID ticketId;

    @Column(nullable = false)
    private UUID authorId;

    @Column(nullable = false)
    private String body;

    private boolean internal;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    protected Message() {
    }

    Message(UUID id, UUID ticketId, UUID authorId, String body, boolean internal) {
        this.id = id;
        this.ticketId = ticketId;
        this.authorId = authorId;
        this.body = body;
        this.internal = internal;
    }

    UUID id() { return id; }
    UUID ticketId() { return ticketId; }
    UUID authorId() { return authorId; }
    String body() { return body; }
    boolean internal() { return internal; }
    Instant createdAt() { return createdAt; }
}
