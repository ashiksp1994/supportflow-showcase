package com.supportflow.sla;

import com.supportflow.tickets.TicketPriority;
import com.supportflow.web.CustomerTier;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.TenantId;

import java.util.UUID;

/** SL-1: targets per customer tier and priority. SL-5: counted 24/7 or in business hours. */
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
    private CustomerTier tier;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private TicketPriority priority;

    private int firstResponseMinutes;
    private int resolutionMinutes;
    private boolean businessHours;

    protected SlaPolicy() {
    }

    SlaPolicy(CustomerTier tier, TicketPriority priority) {
        this.tier = tier;
        this.priority = priority;
    }

    void update(int firstResponseMinutes, int resolutionMinutes, boolean businessHours) {
        this.firstResponseMinutes = firstResponseMinutes;
        this.resolutionMinutes = resolutionMinutes;
        this.businessHours = businessHours;
    }

    CustomerTier tier() { return tier; }
    TicketPriority priority() { return priority; }
    int firstResponseMinutes() { return firstResponseMinutes; }
    int resolutionMinutes() { return resolutionMinutes; }
    boolean businessHours() { return businessHours; }
}
