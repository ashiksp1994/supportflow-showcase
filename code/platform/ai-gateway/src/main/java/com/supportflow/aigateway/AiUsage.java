package com.supportflow.aigateway;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/** One model call: what it was for and how many tokens it cost. */
@Entity
@Immutable
@Table(name = "ai_usage")
class AiUsage {

    @Id
    private UUID id = UUID.randomUUID();

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private String feature;

    @Column(nullable = false)
    private String model;

    private long inputTokens;

    private long outputTokens;

    @Column(nullable = false)
    private Instant at = Instant.now();

    protected AiUsage() {
    }

    AiUsage(String feature, String model, long inputTokens, long outputTokens) {
        this.feature = feature;
        this.model = model;
        this.inputTokens = inputTokens;
        this.outputTokens = outputTokens;
    }
}
