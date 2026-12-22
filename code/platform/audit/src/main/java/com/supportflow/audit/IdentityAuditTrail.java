package com.supportflow.audit;

import com.supportflow.tenancy.TenantContext;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.jspecify.annotations.Nullable;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Identity's security events (supportflow.identity, contract in docs/events.md) → audit entries (RP-2). The audit
 * trail lives in the Ticket service; Identity only publishes. Not idempotent: a redelivered event (rare: a crash
 * between write and offset commit) shows up twice in the trail, which is acceptable for a log.
 */
@Component
class IdentityAuditTrail {

    /** The union of the identity events' fields; each event fills the ones it has. */
    record IdentityEvent(UUID tenantId, @Nullable UUID userId, @Nullable String username, @Nullable String role,
                         boolean accountLocked, @Nullable UUID actorId, boolean suspended, @Nullable String tier) {
    }

    private final AuditLog audit;
    private final JsonMapper json;

    IdentityAuditTrail(AuditLog audit, JsonMapper json) {
        this.audit = audit;
        this.json = json;
    }

    @KafkaListener(topics = "supportflow.identity", groupId = "${spring.application.name}-audit")
    void on(ConsumerRecord<String, String> record) {
        Header type = record.headers().lastHeader("eventType");
        IdentityEvent e = json.readValue(record.value(), IdentityEvent.class);
        @Nullable AuditRecord entry = switch (type == null ? "" : new String(type.value(), StandardCharsets.UTF_8)) {
            case "UserRegistered" -> AuditRecord.of(e.userId(), "user.registered", "user", e.userId(), "role=" + e.role());
            case "LoginSucceeded" -> AuditRecord.of(e.userId(), "auth.login.succeeded", "user", e.userId(), null);
            case "LoginFailed" -> AuditRecord.of(null, e.accountLocked() ? "auth.login.locked" : "auth.login.failed",
                    "username", e.username(), null);
            case "RefreshTokenReuseDetected" -> AuditRecord.of(e.userId(), "auth.token.reuse_detected", "user", e.userId(),
                    "all sessions of this login revoked");
            case "PasswordChanged" -> AuditRecord.of(e.userId(), "auth.password.reset", "user", e.userId(),
                    "password changed; other sessions revoked");
            case "AccountCreated" -> AuditRecord.of(e.actorId(), "user.created", "user", e.userId(),
                    e.username() + " (" + e.role() + ")");
            case "AccountSuspended" -> AuditRecord.of(e.actorId(), e.suspended() ? "user.suspended" : "user.reactivated", "user",
                    e.userId(), e.username() + (e.suspended() ? "; all sessions revoked" : ""));
            case "SessionsRevoked" -> AuditRecord.of(e.actorId(), "user.sessions_revoked", "user", e.userId(), e.username());
            case "TierChanged" -> AuditRecord.of(e.actorId(), "user.tier_changed", "user", e.userId(), e.username() + " -> " + e.tier());
            case "PlatformSettingsSaved" -> AuditRecord.of(e.actorId(), "platform.settings_saved", "platform", e.tenantId(), null);
            default -> null; // an event type added later: ignore until we decide to audit it
        };
        if (entry != null) {
            TenantContext.callAs(e.tenantId(), () -> {
                audit.record(entry);
                return null;
            });
        }
    }
}
