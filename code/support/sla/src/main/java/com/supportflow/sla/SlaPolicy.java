package com.supportflow.sla;

import com.supportflow.tickets.TicketPriority;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.TenantId;

import java.util.UUID;

/** SL-1: targets per priority. Per customer tier comes later, when customers have tiers. */
@Entity
@Table(name = "sla_policies")
class SlaPolicy {

    @Id
    private UUID id = UUID.randomUUID();

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private TicketPriority priority;

    private int firstResponseMinutes;

    private int resolutionMinutes;

    protected SlaPolicy() {
    }

    SlaPolicy(TicketPriority priority, int firstResponseMinutes, int resolutionMinutes) {
        this.priority = priority;
        update(firstResponseMinutes, resolutionMinutes);
    }

    void update(int firstResponseMinutes, int resolutionMinutes) {
        this.firstResponseMinutes = firstResponseMinutes;
        this.resolutionMinutes = resolutionMinutes;
    }

    TicketPriority priority() { return priority; }
    int firstResponseMinutes() { return firstResponseMinutes; }
    int resolutionMinutes() { return resolutionMinutes; }

    int minutesFor(SlaKind kind) {
        return kind == SlaKind.FIRST_RESPONSE ? firstResponseMinutes : resolutionMinutes;
    }
}
