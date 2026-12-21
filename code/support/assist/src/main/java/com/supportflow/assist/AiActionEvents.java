package com.supportflow.assist;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/** Leaves the service on supportflow.ai-actions (see AssistAutoConfiguration): webhooks announce, for example, a credit. */
public final class AiActionEvents {

    private AiActionEvents() {
    }

    /** actorId applied it, approverId allowed it (the same person when no approval was needed). */
    public record AiActionApplied(UUID tenantId, UUID ticketId, long ticketNumber, UUID actionId, String type,
                                  @Nullable String priority, @Nullable Integer percent, UUID actorId, UUID approverId,
                                  Instant at) {
    }
}
