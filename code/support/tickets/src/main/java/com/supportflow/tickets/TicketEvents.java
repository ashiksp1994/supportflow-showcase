package com.supportflow.tickets;

import com.supportflow.web.CustomerTier;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/**
 * Published inside the changing transaction (outbox). {@code at} is when it happened: listeners run later
 * (after commit, or minutes later on a retry), and the SLA clock needs the real time.
 */
public final class TicketEvents {

    private TicketEvents() {
    }

    /** Every ticket event names its ticket: it is the Kafka message key, so one ticket's events stay in order. */
    public sealed interface TicketEvent permits TicketCreated, StatusChanged, PriorityChanged, Assigned, CsatSubmitted, TicketMerged, TicketPurged {
        UUID tenantId();

        UUID ticketId();
    }

    /**
     * Carries the text itself ("event-carried state transfer"): consumers in other services (AI Intelligence) can act
     * without calling back. So supportflow.tickets holds customer text: its retention is a privacy setting.
     * tier: the requester's tier at opening (SL-1): it picks the SLA targets, and AI Intelligence mentions it (AI-7).
     */
    public record TicketCreated(UUID tenantId, UUID ticketId, long number, UUID requesterId, String subject,
                                String description, TicketPriority priority, CustomerTier tier, Instant at) implements TicketEvent {
    }

    /**
     * TK-8: ticket #number (a duplicate) was merged into #intoNumber; it is CLOSED (a StatusChanged is published too).
     * Conversation adds an internal note to the target. Both tickets belong to the same customer.
     */
    public record TicketMerged(UUID tenantId, UUID ticketId, long number, UUID intoTicketId, long intoNumber,
                               UUID actorId, Instant at) implements TicketEvent {
    }

    /**
     * Retention (GDPR storage limitation): the ticket was closed long enough ago that it was deleted, with its
     * attachments. Every service that copied anything about it deletes its copy (messages, AI read models, reports).
     */
    public record TicketPurged(UUID tenantId, UUID ticketId, long number, Instant at) implements TicketEvent {
    }

    /**
     * Received from the Conversation service (supportflow.conversations), then republished in-process for SLA and
     * email. Not a TicketEvent: it doesn't go back out on supportflow.tickets. {@code body} is null for internal notes.
     */
    public record MessagePosted(UUID tenantId, UUID ticketId, long number, UUID messageId, UUID authorId,
                                boolean byStaff, boolean internal, @Nullable String body, Instant at) {
    }

    public record StatusChanged(UUID tenantId, UUID ticketId, long number, UUID actorId,
                                TicketStatus from, TicketStatus to, Instant at) implements TicketEvent {
    }

    public record PriorityChanged(UUID tenantId, UUID ticketId, long number, UUID actorId,
                                  TicketPriority from, TicketPriority to, Instant at) implements TicketEvent {
    }

    /** RP-3: the requester rated the resolution (1-5). The comment stays in the Ticket service. */
    public record CsatSubmitted(UUID tenantId, UUID ticketId, long number, UUID actorId, int rating, Instant at) implements TicketEvent {
    }

    public record Assigned(UUID tenantId, UUID ticketId, long number, UUID actorId,
                           @Nullable UUID assigneeId) implements TicketEvent {
    }
}
