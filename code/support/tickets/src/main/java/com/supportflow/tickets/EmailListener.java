package com.supportflow.tickets;

import com.supportflow.tenancy.TenantContext;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** supportflow.integration → tickets opened by email (the Integration service checked the sender is a known customer). */
@Component
class EmailListener {

    private static final Logger log = LoggerFactory.getLogger(EmailListener.class);

    record EmailTicketRequested(UUID tenantId, UUID requestId, UUID requesterId, String subject, String body) {
    }

    private final TicketService tickets;
    private final JsonMapper json;

    EmailListener(TicketService tickets, JsonMapper json) {
        this.tickets = tickets;
        this.json = json;
    }

    @KafkaListener(topics = "supportflow.integration", groupId = "${spring.application.name}-email")
    void on(ConsumerRecord<String, String> record) {
        Header type = record.headers().lastHeader("eventType");
        if (type == null || !"EmailTicketRequested".equals(new String(type.value(), StandardCharsets.UTF_8))) {
            return; // replies are Conversation's
        }
        EmailTicketRequested e = json.readValue(record.value(), EmailTicketRequested.class);
        boolean opened = TenantContext.callAs(e.tenantId(), () -> tickets.createFromEmail(e.requestId(), e.requesterId(), e.subject(), e.body()));
        if (!opened) {
            log.info("Email {} not opened as a ticket (duplicate, or the sender is no longer a customer)", e.requestId());
        }
    }
}
