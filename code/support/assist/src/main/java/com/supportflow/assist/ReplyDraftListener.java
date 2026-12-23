package com.supportflow.assist;

import com.supportflow.tenancy.TenantContext;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

/**
 * Consumes supportflow.ai (published by the Python AI Intelligence service). The offset is committed after this
 * method returns; if it throws, Spring Kafka retries the record, then copies it to {@code <topic>.dlt} (EventsConfiguration).
 */
@Component
class ReplyDraftListener {

    static final String TOPIC = "supportflow.ai";

    private final ReplyDrafts drafts;
    private final AiActions analyses;
    private final JsonMapper json;

    ReplyDraftListener(ReplyDrafts drafts, AiActions analyses, JsonMapper json) {
        this.drafts = drafts;
        this.analyses = analyses;
        this.json = json;
    }

    @KafkaListener(topics = TOPIC, groupId = "${spring.application.name}")
    void on(ConsumerRecord<String, String> record) {
        Header type = record.headers().lastHeader("eventType");
        switch (type == null ? "" : new String(type.value(), StandardCharsets.UTF_8)) {
            case "ReplyDraftSuggested" -> {
                var event = json.readValue(record.value(), ReplyDrafts.DraftSuggested.class);
                // Tenant first, then the transaction inside save(): Hibernate reads the tenant when the session opens.
                TenantContext.callAs(event.tenantId(), () -> {
                    drafts.save(event);
                    return null;
                });
            }
            case "TicketAnalyzed" -> {
                var event = json.readValue(record.value(), AiActions.Analyzed.class);
                TenantContext.callAs(event.tenantId(), () -> {
                    analyses.save(event);
                    return null;
                });
            }
            default -> { } // other event types on this topic are for other consumers
        }
    }
}
