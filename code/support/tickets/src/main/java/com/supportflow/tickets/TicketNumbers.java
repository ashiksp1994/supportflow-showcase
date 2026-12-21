package com.supportflow.tickets;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Next per-tenant ticket number, safe under concurrency: one atomic UPSERT on a counter row.
 * The row lock is held until the surrounding transaction commits, so two tickets can't get the same number.
 * Native SQL bypasses @TenantId, so the tenant is passed explicitly.
 */
@Component
class TicketNumbers {

    private final JdbcClient jdbc;

    TicketNumbers(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    long next(UUID tenantId) {
        return jdbc.sql("""
                        INSERT INTO ticket_counters (tenant_id, last_number) VALUES (:tenant, 1)
                        ON CONFLICT (tenant_id) DO UPDATE SET last_number = ticket_counters.last_number + 1
                        RETURNING last_number""")
                .param("tenant", tenantId)
                .query(Long.class)
                .single();
    }
}
