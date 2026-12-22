package com.supportflow.sla;

import com.supportflow.tenancy.TenantContext;
import com.supportflow.tickets.TicketEvents.MessagePosted;
import com.supportflow.tickets.TicketEvents.PriorityChanged;
import com.supportflow.tickets.TicketEvents.StatusChanged;
import com.supportflow.tickets.TicketEvents.TicketCreated;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

import java.util.UUID;

/** Ticket events → SLA clocks. Async and retried by the outbox, so every reaction is idempotent. */
@Component
class SlaTicketListener {

    private final SlaService sla;

    SlaTicketListener(SlaService sla) {
        this.sla = sla;
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(TicketCreated e) {
        inTenant(e.tenantId(), () -> sla.ticketCreated(e.ticketId(), e.number(), e.priority(), e.tier(), e.at()));
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(MessagePosted e) {
        if (e.byStaff() && !e.internal()) {
            inTenant(e.tenantId(), () -> sla.staffReplied(e.ticketId(), e.at()));
        }
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(StatusChanged e) {
        inTenant(e.tenantId(), () -> sla.statusChanged(e.ticketId(), e.to(), e.at()));
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(PriorityChanged e) {
        inTenant(e.tenantId(), () -> sla.priorityChanged(e.ticketId(), e.to()));
    }

    private static void inTenant(UUID tenantId, Runnable work) {
        TenantContext.callAs(tenantId, () -> {
            work.run();
            return null;
        });
    }
}
