package com.supportflow.directory;

import com.supportflow.web.CustomerTier;
import org.jspecify.annotations.Nullable;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import com.supportflow.tenancy.TenantContext;
import com.supportflow.web.Role;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/**
 * Reads supportflow.users (UserUpserted, contract in docs/events.md). Each service has its own consumer group, so
 * each gets every message; a new group starts at the beginning of the compacted topic and copies every user.
 * A failing message is retried, then parked on supportflow.users.dlt (EventsConfiguration). An erased person arrives
 * as an ordinary update with name "Deleted user" and no email: the directory keeps the id so tickets still resolve.
 */
@Component
class DirectoryListener {

    private final UserDirectory directory;
    private final JsonMapper json;

    DirectoryListener(UserDirectory directory, JsonMapper json) {
        this.directory = directory;
        this.json = json;
    }

    /** Identity's UserUpserted, as this service reads it (its own copy of the contract, not Identity's class). */
    record UserUpserted(UUID tenantId, UUID userId, String username, @Nullable String email, String name, Role role,
                        @Nullable CustomerTier tier) { // null in messages from before SL-1
    }

    @KafkaListener(topics = "supportflow.users", groupId = "${spring.application.name}-directory")
    void on(ConsumerRecord<String, String> record) { // raw record: the shared converter would parse the JSON itself
        UserUpserted e = json.readValue(record.value(), UserUpserted.class);
        TenantContext.callAs(e.tenantId(), () -> {
            directory.upsert(e.userId(), e.username(), e.email(), e.name(), e.role(),
                    e.tier() == null ? CustomerTier.STANDARD : e.tier());
            return null;
        });
    }
}
