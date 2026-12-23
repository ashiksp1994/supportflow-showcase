package com.supportflow.tickets;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import com.supportflow.tenancy.TenantContext;
import com.supportflow.tickets.TicketEvents.MessagePosted;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * supportflow.conversations → ticket status, SLA, email (choreography: Conversation doesn't know who reacts).
 * If handling fails, Spring Kafka retries the record, then copies it to {@code <topic>.dlt} (EventsConfiguration).
 */
@Component
class ConversationEventsListener {

    private final TicketService tickets;
    private final JsonMapper json;

    ConversationEventsListener(TicketService tickets, JsonMapper json) {
        this.tickets = tickets;
        this.json = json;
    }

    @KafkaListener(topics = "supportflow.conversations", groupId = "${spring.application.name}")
    void on(ConsumerRecord<String, String> record) { // raw record: the shared converter would parse the JSON itself
        MessagePosted e = json.readValue(record.value(), MessagePosted.class);
        TenantContext.callAs(e.tenantId(), () -> {
            tickets.messagePosted(e);
            return null;
        });
    }
}
