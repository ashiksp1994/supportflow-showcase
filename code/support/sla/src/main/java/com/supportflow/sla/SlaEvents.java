package com.supportflow.sla;

import java.time.Instant;
import java.util.UUID;

/** SL-3: published by the scanner; someone else decides who gets told (app glue sends the emails). */
public final class SlaEvents {

    private SlaEvents() {
    }

    /** The SLA outcomes, sent to Kafka (supportflow.sla, keyed by ticket) for reporting. */
    public sealed interface SlaOutcome permits SlaMet, SlaBreached {
        UUID ticketId();
    }

    public record SlaAtRisk(UUID tenantId, UUID ticketId, long ticketNumber, SlaKind kind, Instant dueAt) {
    }

    public record SlaBreached(UUID tenantId, UUID ticketId, long ticketNumber, SlaKind kind, Instant dueAt) implements SlaOutcome {
    }

    /** The clock stopped because the goal was reached: on time if {@code metAt} is not after {@code dueAt}. */
    public record SlaMet(UUID tenantId, UUID ticketId, long ticketNumber, SlaKind kind, Instant dueAt, Instant metAt) implements SlaOutcome {
    }
}
