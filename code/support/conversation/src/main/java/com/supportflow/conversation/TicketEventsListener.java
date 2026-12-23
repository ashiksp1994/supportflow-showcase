package com.supportflow.conversation;

import com.supportflow.tenancy.TenantContext;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.jspecify.annotations.Nullable;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** supportflow.tickets → the local ticket copy. Keyed by ticket, so a ticket's events arrive in order. */
@Component
class TicketEventsListener {

    /** The fields of TicketCreated, StatusChanged, TicketMerged and TicketPurged this service uses; other fields are ignored. */
    record TicketEvent(UUID tenantId, UUID ticketId, long number, @Nullable UUID requesterId, @Nullable String to,
                       @Nullable UUID intoTicketId, @Nullable UUID actorId) {
    }

    private final ConversationService conversation;
    private final JsonMapper json;

    TicketEventsListener(ConversationService conversation, JsonMapper json) {
        this.conversation = conversation;
        this.json = json;
    }

    @KafkaListener(topics = "supportflow.tickets", groupId = "${spring.application.name}")
    void on(ConsumerRecord<String, String> record) {
        Header type = record.headers().lastHeader("eventType");
        String eventType = type == null ? "" : new String(type.value(), StandardCharsets.UTF_8);
        if (!java.util.Set.of("TicketCreated", "StatusChanged", "TicketMerged", "TicketPurged").contains(eventType)) {
            return;
        }
        TicketEvent e = json.readValue(record.value(), TicketEvent.class);
        TenantContext.callAs(e.tenantId(), () -> {
            if (eventType.equals("TicketCreated")) {
                conversation.ticketCreated(e.ticketId(), e.number(), java.util.Objects.requireNonNull(e.requesterId()));
            } else if (eventType.equals("TicketPurged")) {
                conversation.ticketPurged(e.ticketId());
            } else if (eventType.equals("TicketMerged")) {
                conversation.ticketMerged(e.ticketId(), e.number(), java.util.Objects.requireNonNull(e.intoTicketId()),
                        java.util.Objects.requireNonNull(e.actorId()));
            } else {
                conversation.ticketStatusChanged(e.ticketId(), java.util.Objects.requireNonNull(e.to()));
            }
            return null;
        });
    }
}
