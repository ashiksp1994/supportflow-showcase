package com.supportflow.tickets;

import java.util.Map;
import java.util.Set;

/**
 * Ticket lifecycle (docs/requirements.md §5.2). The allowed manual moves are listed in one place,
 * so the rules are easy to read and test.
 * <pre>
 * NEW ─▶ OPEN ⇄ PENDING (waiting on customer)
 *          └──────┴──▶ RESOLVED ─▶ CLOSED (final)
 *                         └──▶ OPEN (reopened)
 * </pre>
 */
public enum TicketStatus {
    NEW, OPEN, PENDING, RESOLVED, CLOSED;

    private static final Map<TicketStatus, Set<TicketStatus>> ALLOWED = Map.of(
            NEW, Set.of(OPEN, PENDING, RESOLVED),
            OPEN, Set.of(PENDING, RESOLVED),
            PENDING, Set.of(OPEN, RESOLVED),
            RESOLVED, Set.of(OPEN, CLOSED),
            CLOSED, Set.of());

    public boolean canMoveTo(TicketStatus next) {
        return ALLOWED.get(this).contains(next);
    }
}
