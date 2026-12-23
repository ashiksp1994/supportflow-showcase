package com.supportflow.tickets;

import com.supportflow.files.FileStorage;
import com.supportflow.tenancy.TenantContext;
import com.supportflow.tickets.TicketEvents.TicketPurged;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * GDPR storage limitation (Art. 5(1)(e)): a ticket resolved or closed longer ago than the retention period is
 * deleted with its attachments. SLA timers and AI insights/drafts/actions go with it (ON DELETE CASCADE);
 * TicketPurged tells the other services (Conversation, Intelligence, Reporting) to delete their copies.
 * Across all tenants, so plain SQL (@TenantId would hide every row), like the SLA scanner.
 */
@Component
public class TicketRetention {

    private final JdbcClient jdbc;
    private final FileStorage files;
    private final ApplicationEventPublisher events;
    private final Duration keepClosed;

    TicketRetention(JdbcClient jdbc, FileStorage files, ApplicationEventPublisher events,
                    @Value("${supportflow.retention.closed-tickets:P730D}") Duration keepClosed) {
        this.jdbc = jdbc;
        this.files = files;
        this.events = events;
        this.keepClosed = keepClosed;
    }

    /** Daily; at most 200 tickets per run so one transaction stays small (a backlog clears over a few nights). */
    @Scheduled(cron = "${supportflow.retention.cron:0 20 3 * * *}")
    @SchedulerLock(name = "ticket-retention")
    @Transactional
    public void purge() {
        Instant now = Instant.now();
        // Duplicates merged into a doomed ticket keep existing: unlink them in the same statement (FKs are checked at its end).
        jdbc.sql("""
                        WITH doomed AS (SELECT id FROM tickets WHERE status IN ('RESOLVED', 'CLOSED') AND updated_at < ?
                                        ORDER BY updated_at LIMIT 200),
                             unlinked AS (UPDATE tickets SET merged_into_id = NULL
                                          WHERE merged_into_id IN (SELECT id FROM doomed) AND id NOT IN (SELECT id FROM doomed))
                        DELETE FROM tickets WHERE id IN (SELECT id FROM doomed) RETURNING tenant_id, id, number""")
                .param(java.sql.Timestamp.from(now.minus(keepClosed)))
                .query((rs, i) -> new TicketPurged(rs.getObject("tenant_id", UUID.class), rs.getObject("id", UUID.class),
                        rs.getLong("number"), now))
                .list()
                .forEach(purged -> TenantContext.callAs(purged.tenantId(), () -> {
                    files.deleteAll(TicketAttachmentController.OWNER, purged.ticketId().toString());
                    events.publishEvent(purged);
                    return null;
                }));
    }
}
