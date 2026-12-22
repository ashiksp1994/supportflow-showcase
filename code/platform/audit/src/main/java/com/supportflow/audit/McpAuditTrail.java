package com.supportflow.audit;

import com.supportflow.tenancy.TenantContext;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.jspecify.annotations.Nullable;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/**
 * Phase 19: what AI assistants did, from the MCP server's ToolCalled events (supportflow.mcp, docs/events.md). The
 * actor is the person the assistant acts for; the details name the tool and the assistant. What the tool changed is
 * audited by the API it called, as that person, like any other change.
 */
@Component
class McpAuditTrail {

    record ToolCalled(UUID tenantId, UUID userId, String tool, @Nullable Long ticketNumber, String client) {
    }

    private final AuditLog audit;
    private final JsonMapper json;

    McpAuditTrail(AuditLog audit, JsonMapper json) {
        this.audit = audit;
        this.json = json;
    }

    @KafkaListener(topics = "supportflow.mcp", groupId = "${spring.application.name}-audit")
    void on(ConsumerRecord<String, String> record) {
        ToolCalled e = json.readValue(record.value(), ToolCalled.class);
        TenantContext.callAs(e.tenantId(), () -> {
            audit.record(AuditRecord.of(e.userId(), "mcp.tool_called", e.ticketNumber() == null ? "tool" : "ticket",
                    e.ticketNumber() == null ? e.tool() : "#" + e.ticketNumber(), e.tool() + " via " + e.client()));
            return null;
        });
    }
}
