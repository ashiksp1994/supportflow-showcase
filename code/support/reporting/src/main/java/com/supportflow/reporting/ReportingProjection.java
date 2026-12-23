package com.supportflow.reporting;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/**
 * Events → the read model. Every write is an upsert that sets values (never "+1"), so a redelivered or replayed event
 * leaves the same result: no processed-events table needed. Unknown event types are ignored (docs/events.md).
 */
@Component
class ReportingProjection {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    ReportingProjection(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @KafkaListener(topics = {"supportflow.tickets", "supportflow.conversations", "supportflow.sla"},
            groupId = "${spring.application.name}-reporting")
    @Transactional
    void on(ConsumerRecord<String, String> record) {
        Header type = record.headers().lastHeader("eventType");
        if (type == null) {
            return;
        }
        apply(new String(type.value(), StandardCharsets.UTF_8), json.readTree(record.value()));
    }

    void apply(String eventType, JsonNode e) {
        UUID ticket = uuid(e, "ticketId");
        UUID tenant = uuid(e, "tenantId");
        switch (eventType) {
            case "TicketCreated" -> upsert(ticket, tenant, """
                    number = EXCLUDED.number, created_at = EXCLUDED.created_at,
                    status = COALESCE(reporting_tickets.status, EXCLUDED.status),
                    priority = COALESCE(reporting_tickets.priority, EXCLUDED.priority)""",
                    "number, status, priority, created_at", e.get("number").asLong(), "NEW", e.get("priority").asString(), time(e, "at"));
            case "StatusChanged" -> {
                String to = e.get("to").asString();
                boolean resolved = to.equals("RESOLVED");
                boolean stillResolved = to.equals("CLOSED");
                upsert(ticket, tenant, """
                        status = EXCLUDED.status,
                        resolved_at = CASE WHEN %s THEN EXCLUDED.resolved_at WHEN %s THEN reporting_tickets.resolved_at END,
                        resolved_by = CASE WHEN %1$s THEN EXCLUDED.resolved_by WHEN %2$s THEN reporting_tickets.resolved_by END"""
                                .formatted(resolved, stillResolved),
                        "status, resolved_at, resolved_by", to, resolved ? time(e, "at") : null, resolved ? uuid(e, "actorId") : null);
            }
            case "PriorityChanged" -> upsert(ticket, tenant, "priority = EXCLUDED.priority", "priority", e.get("to").asString());
            case "Assigned" -> upsert(ticket, tenant, "assignee_id = EXCLUDED.assignee_id", "assignee_id",
                    e.hasNonNull("assigneeId") ? uuid(e, "assigneeId") : null);
            case "CsatSubmitted" -> upsert(ticket, tenant, "rating = EXCLUDED.rating, rated_at = EXCLUDED.rated_at",
                    "rating, rated_at", e.get("rating").asInt(), time(e, "at"));
            case "MessagePosted" -> {
                if (e.get("byStaff").asBoolean() && !e.get("internal").asBoolean()) {
                    upsert(ticket, tenant, """
                            first_response_at = LEAST(COALESCE(reporting_tickets.first_response_at, EXCLUDED.first_response_at),
                                                      EXCLUDED.first_response_at)""", "first_response_at", time(e, "at"));
                }
            }
            case "SlaBreached", "SlaMet" -> {
                boolean onTime = eventType.equals("SlaMet") && !time(e, "metAt").after(time(e, "dueAt"));
                Timestamp decided = eventType.equals("SlaMet") ? time(e, "metAt") : time(e, "dueAt");
                jdbc.sql("""
                                INSERT INTO reporting_sla (ticket_id, kind, tenant_id, outcome, decided_at) VALUES (?, ?, ?, ?, ?)
                                ON CONFLICT (ticket_id, kind) DO UPDATE SET
                                  outcome = CASE WHEN reporting_sla.outcome = 'BREACHED' THEN 'BREACHED' ELSE EXCLUDED.outcome END,
                                  decided_at = CASE WHEN reporting_sla.outcome = 'BREACHED' THEN reporting_sla.decided_at ELSE EXCLUDED.decided_at END""")
                        .params(ticket, e.get("kind").asString(), tenant, onTime ? "MET" : "BREACHED", decided)
                        .update();
            }
            case "TicketPurged" -> { // retention: the ticket is gone everywhere (charts cover 30 days; purged tickets are years old)
                jdbc.sql("DELETE FROM reporting_sla WHERE ticket_id = ?").param(ticket).update();
                jdbc.sql("DELETE FROM reporting_tickets WHERE ticket_id = ?").param(ticket).update();
            }
            default -> { } // other events (e.g. SlaAtRisk) aren't reported on
        }
    }

    /** INSERT the ticket's row with these columns, or UPDATE it with {@code onConflict}. */
    private void upsert(UUID ticket, UUID tenant, String onConflict, String columns, @Nullable Object... values) {
        String placeholders = ", ?".repeat(values.length);
        Object[] params = new Object[values.length + 2];
        params[0] = ticket;
        params[1] = tenant;
        System.arraycopy(values, 0, params, 2, values.length);
        jdbc.sql("INSERT INTO reporting_tickets (ticket_id, tenant_id, " + columns + ") VALUES (?, ?" + placeholders + ") "
                        + "ON CONFLICT (ticket_id) DO UPDATE SET " + onConflict)
                .params(params)
                .update();
    }

    private static UUID uuid(JsonNode e, String field) {
        return UUID.fromString(e.get(field).asString());
    }

    private static Timestamp time(JsonNode e, String field) {
        return Timestamp.from(Instant.parse(e.get(field).asString()));
    }
}
