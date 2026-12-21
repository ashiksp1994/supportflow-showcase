package com.supportflow.sla;

import com.supportflow.sla.SlaEvents.SlaAtRisk;
import com.supportflow.sla.SlaEvents.SlaBreached;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * SL-3: finds timers that just crossed 80% or their deadline, across ALL tenants (plain SQL, on purpose:
 * this system job has no tenant, and @TenantId would hide every row).
 *
 * <p>No ShedLock needed here: each UPDATE ... RETURNING claims rows atomically (warned_at IS NULL is part of
 * the WHERE), so two app instances running this at once can never alert twice for the same timer.
 */
@Component
class SlaScanner {

    private static final String PAUSED_OR_MET = "met_at IS NULL AND paused_at IS NULL";

    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;
    private final MeterRegistry meters;

    SlaScanner(JdbcClient jdbc, ApplicationEventPublisher events, MeterRegistry meters) {
        this.jdbc = jdbc;
        this.events = events;
        this.meters = meters;
    }

    /** Claims and announces in one transaction: if publishing fails, the claim rolls back and the next run retries. */
    @Scheduled(fixedDelayString = "${supportflow.sla.scan-every:PT30S}")
    @Transactional
    public void scan() {
        claim("warned_at", "warn_at").forEach(t -> events.publishEvent(new SlaAtRisk(t.tenantId, t.ticketId, t.number, t.kind, t.dueAt)));
        claim("breached_at", "due_at").forEach(t -> {
            events.publishEvent(new SlaBreached(t.tenantId, t.ticketId, t.number, t.kind, t.dueAt));
            meters.counter("supportflow.sla.breaches", "kind", t.kind.name()).increment(); // per clock: first response, resolution
        });
    }

    private List<Claimed> claim(String flagColumn, String timeColumn) {
        return jdbc.sql("""
                        UPDATE sla_timers SET %1$s = now()
                        WHERE %1$s IS NULL AND %2$s <= now() AND %3$s
                        RETURNING tenant_id, ticket_id, ticket_number, kind, due_at""".formatted(flagColumn, timeColumn, PAUSED_OR_MET))
                .query(SlaScanner::row)
                .list();
    }

    private static Claimed row(ResultSet rs, int i) throws SQLException {
        return new Claimed(rs.getObject("tenant_id", UUID.class), rs.getObject("ticket_id", UUID.class), rs.getLong("ticket_number"),
                SlaKind.valueOf(rs.getString("kind")), rs.getTimestamp("due_at").toInstant());
    }

    private record Claimed(UUID tenantId, UUID ticketId, long number, SlaKind kind, Instant dueAt) {
    }
}
