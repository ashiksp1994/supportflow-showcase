package com.supportflow.conversation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.TenantId;

import java.util.UUID;

/** Ticket's facts as far as Conversation needs them, copied from supportflow.tickets. Ticket owns the real ones. */
@Entity
@Table(name = "conversation_tickets")
class ConversationTicket {

    @Id
    private UUID id;

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    private long number;
    private UUID requesterId;
    private String status;

    protected ConversationTicket() {
    }

    ConversationTicket(UUID id, long number, UUID requesterId, String status) {
        this.id = id;
        this.number = number;
        this.requesterId = requesterId;
        this.status = status;
    }

    UUID id() { return id; }
    long number() { return number; }
    UUID requesterId() { return requesterId; }
    boolean isClosed() { return "CLOSED".equals(status); }

    void status(String status) {
        this.status = status;
    }
}
