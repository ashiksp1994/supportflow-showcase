package com.supportflow.tickets;

import org.junit.jupiter.api.Test;

import static com.supportflow.tickets.TicketStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Plain unit test: no Spring, no database, runs in milliseconds. */
class TicketStatusTest {

    @Test
    void normalLifecycleIsAllowed() {
        assertThat(NEW.canMoveTo(OPEN)).isTrue();
        assertThat(OPEN.canMoveTo(PENDING)).isTrue();
        assertThat(PENDING.canMoveTo(OPEN)).isTrue();
        assertThat(OPEN.canMoveTo(RESOLVED)).isTrue();
        assertThat(RESOLVED.canMoveTo(OPEN)).as("reopen").isTrue();
        assertThat(RESOLVED.canMoveTo(CLOSED)).isTrue();
    }

    @Test
    void closedIsFinalAndStepsCannotBeSkippedBackwards() {
        for (TicketStatus any : values()) {
            assertThat(CLOSED.canMoveTo(any)).as("CLOSED -> " + any).isFalse();
        }
        assertThat(OPEN.canMoveTo(NEW)).isFalse();
        assertThat(OPEN.canMoveTo(CLOSED)).as("must be resolved first").isFalse();
    }
}
