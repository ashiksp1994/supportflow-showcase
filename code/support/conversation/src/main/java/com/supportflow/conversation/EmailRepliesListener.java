package com.supportflow.conversation;

import com.supportflow.directory.UserDirectory;
import com.supportflow.tenancy.TenantContext;
import com.supportflow.web.CurrentUser;
import com.supportflow.web.Role;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** supportflow.integration → a customer's emailed reply ("[#123]" in the subject) becomes a message on that ticket. */
@Component
class EmailRepliesListener {

    private static final Logger log = LoggerFactory.getLogger(EmailRepliesListener.class);

    record EmailReplyReceived(UUID tenantId, UUID requestId, UUID authorId, long ticketNumber, String body) {
    }

    private final ConversationService conversation;
    private final UserDirectory users;
    private final JsonMapper json;

    EmailRepliesListener(ConversationService conversation, UserDirectory users, JsonMapper json) {
        this.conversation = conversation;
        this.users = users;
        this.json = json;
    }

    @KafkaListener(topics = "supportflow.integration", groupId = "${spring.application.name}-email-replies")
    void on(ConsumerRecord<String, String> record) {
        Header type = record.headers().lastHeader("eventType");
        if (type == null || !"EmailReplyReceived".equals(new String(type.value(), StandardCharsets.UTF_8))) {
            return; // new tickets are Ticket's
        }
        EmailReplyReceived e = json.readValue(record.value(), EmailReplyReceived.class);
        boolean posted = TenantContext.callAs(e.tenantId(), () -> users.findById(e.authorId())
                .filter(p -> p.role() == Role.CUSTOMER)
                .map(p -> conversation.postFromEmail(new CurrentUser(p.id(), e.tenantId(), Role.CUSTOMER, p.name()),
                        e.ticketNumber(), e.requestId(), e.body()))
                .orElse(false));
        if (!posted) {
            log.info("Emailed reply {} to ticket #{} ignored (duplicate, closed, or not the sender's ticket)", e.requestId(), e.ticketNumber());
        }
    }
}
