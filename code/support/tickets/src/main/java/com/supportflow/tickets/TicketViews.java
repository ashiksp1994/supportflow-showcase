package com.supportflow.tickets;

import com.supportflow.web.CustomerTier;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/** What the API returns. Names are resolved for display, so the UI never needs a second lookup. */
public final class TicketViews {

    private TicketViews() {
    }

    public record TicketSummary(UUID id, long number, String subject, TicketStatus status, TicketPriority priority,
                                UUID requesterId, String requesterName,
                                @Nullable UUID assigneeId, @Nullable String assigneeName,
                                Instant createdAt, Instant updatedAt) {
    }

    public record TicketDetail(UUID id, long number, String subject, String description,
                               TicketStatus status, TicketPriority priority,
                               UUID requesterId, String requesterName,
                               @Nullable UUID assigneeId, @Nullable String assigneeName,
                               Instant createdAt, Instant updatedAt, @Nullable Instant resolvedAt,
                               @Nullable Integer rating, @Nullable String ratingComment,
                               CustomerTier tier, @Nullable UUID mergedIntoId, @Nullable Long mergedIntoNumber) {
    }

    /** Queue filter: assignee is "me", "unassigned", a user id, or absent for everyone. */
    public record TicketFilter(@Nullable TicketStatus status, @Nullable TicketPriority priority,
                               @Nullable String assignee) {
    }
}
