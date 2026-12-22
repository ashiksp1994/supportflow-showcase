package com.supportflow.tickets;

import com.supportflow.web.CustomerTier;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.TenantId;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tickets")
class Ticket {

    @Id
    private UUID id = UUID.randomUUID();

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** Human-friendly per-tenant number (#1, #2, ...), shown to customers instead of the UUID. */
    @Column(nullable = false, updatable = false)
    private long number;

    @Column(nullable = false)
    private String subject;

    @Column(nullable = false)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TicketStatus status = TicketStatus.NEW;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TicketPriority priority = TicketPriority.NORMAL;

    @Column(nullable = false, updatable = false)
    private UUID requesterId;

    /** SL-1: the requester's tier at opening time. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private CustomerTier tier = CustomerTier.STANDARD;

    /** TK-8: set when this ticket was merged into another (it is then CLOSED). */
    private @Nullable UUID mergedIntoId;
    private @Nullable Long mergedIntoNumber;

    private @Nullable UUID assigneeId;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(nullable = false)
    private Instant updatedAt = createdAt;

    private @Nullable Instant resolvedAt;

    private @Nullable Integer rating;
    private @Nullable String ratingComment;
    private @Nullable Instant ratedAt;

    @Version
    private @Nullable Long version; // two agents editing at once: the second save fails (409) instead of silently overwriting

    protected Ticket() {
    }

    Ticket(long number, String subject, String description, UUID requesterId, CustomerTier tier) {
        this.number = number;
        this.subject = subject;
        this.description = description;
        this.requesterId = requesterId;
        this.tier = tier;
    }

    void markMergedInto(Ticket target) {
        mergedIntoId = target.id;
        mergedIntoNumber = target.number;
    }

    void moveTo(TicketStatus next) {
        status = next;
        resolvedAt = next == TicketStatus.RESOLVED ? Instant.now() : (next == TicketStatus.CLOSED ? resolvedAt : null);
        touch();
    }

    void changePriority(TicketPriority next) {
        priority = next;
        touch();
    }

    void assign(@Nullable UUID assignee) {
        assigneeId = assignee;
        touch();
    }

    void rate(int stars, @Nullable String comment) {
        rating = stars;
        ratingComment = comment == null || comment.isBlank() ? null : comment.trim();
        ratedAt = Instant.now();
        touch();
    }

    void touch() {
        updatedAt = Instant.now();
    }

    UUID id() { return id; }
    UUID tenantId() { return tenantId; }
    long number() { return number; }
    String subject() { return subject; }
    String description() { return description; }
    TicketStatus status() { return status; }
    TicketPriority priority() { return priority; }
    UUID requesterId() { return requesterId; }
    @Nullable UUID assigneeId() { return assigneeId; }
    Instant createdAt() { return createdAt; }
    Instant updatedAt() { return updatedAt; }
    @Nullable Instant resolvedAt() { return resolvedAt; }
    @Nullable Integer rating() { return rating; }
    @Nullable String ratingComment() { return ratingComment; }
    CustomerTier tier() { return tier; }
    @Nullable UUID mergedIntoId() { return mergedIntoId; }
    @Nullable Long mergedIntoNumber() { return mergedIntoNumber; }
}
