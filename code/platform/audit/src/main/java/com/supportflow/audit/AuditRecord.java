package com.supportflow.audit;

import org.jspecify.annotations.Nullable;
import java.time.Instant;
import java.util.UUID;

/**
 * One audited fact. {@code action} is a dotted name like "auth.login.failed".
 * actorId is null for anonymous or system actions; target and details are optional.
 */
public record AuditRecord(Instant occurredAt, @Nullable UUID actorId, String action,
                          @Nullable String targetType, @Nullable String targetId, @Nullable String details) {

    public static AuditRecord of(@Nullable UUID actorId, String action, @Nullable String targetType,
                                 @Nullable Object targetId, @Nullable String details) {
        return new AuditRecord(Instant.now(), actorId, action, targetType,
                targetId == null ? null : targetId.toString(), details);
    }
}
