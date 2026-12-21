package com.supportflow.assist;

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

/** AI-2: a reply the AI Intelligence service suggested for a customer message. Never sent by itself. */
@Entity
@Table(name = "reply_drafts")
class ReplyDraft {

    enum Outcome { DRAFTED, NO_MATCH, NO_ANSWER }

    enum Status { SUGGESTED, USED, DISMISSED }

    @Id
    private UUID id;

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false, updatable = false)
    private UUID ticketId;

    @Column(nullable = false, updatable = false)
    private UUID triggerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Outcome outcome;

    @Column(updatable = false)
    private @Nullable String reply;

    @Column(nullable = false, updatable = false)
    private String citations;

    @Column(updatable = false)
    private @Nullable String model;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private @Nullable Instant decidedAt;

    private @Nullable UUID decidedBy;

    protected ReplyDraft() {
    }

    ReplyDraft(UUID ticketId, UUID triggerId, Outcome outcome, @Nullable String reply, String citationsJson, @Nullable String model) {
        this.id = UUID.randomUUID();
        this.ticketId = ticketId;
        this.triggerId = triggerId;
        this.outcome = outcome;
        this.reply = reply;
        this.citations = citationsJson;
        this.model = model;
        this.status = Status.SUGGESTED;
        this.createdAt = Instant.now();
    }

    /** Only once: a used or dismissed draft stays that way (it is the record of what the agent thought of it). */
    boolean decide(Status decision, UUID agentId) {
        if (status != Status.SUGGESTED || decision == Status.SUGGESTED) {
            return false;
        }
        status = decision;
        decidedAt = Instant.now();
        decidedBy = agentId;
        return true;
    }

    UUID id() { return id; }
    UUID ticketId() { return ticketId; }
    UUID triggerId() { return triggerId; }
    Outcome outcome() { return outcome; }
    @Nullable String reply() { return reply; }
    String citations() { return citations; }
    Status status() { return status; }
    Instant createdAt() { return createdAt; }
}
