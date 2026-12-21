package com.supportflow.conversation;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/** What Conversation publishes (supportflow.conversations; contract in docs/events.md). */
public final class ConversationEvents {

    private ConversationEvents() {
    }

    /**
     * Same shape as before the split. {@code body} is null for internal notes: staff-only text never leaves
     * this service. Ticket reacts to it (status, SLA, email); AI Intelligence drafts replies to customers.
     */
    public record MessagePosted(UUID tenantId, UUID ticketId, long number, UUID messageId, UUID authorId,
                                boolean byStaff, boolean internal, @Nullable String body, Instant at) {
    }
}
