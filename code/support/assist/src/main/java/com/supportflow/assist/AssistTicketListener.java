package com.supportflow.assist;

import com.supportflow.tenancy.TenantContext;
import com.supportflow.tickets.TicketEvents.TicketCreated;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/** New ticket → AI triage, after the ticket is committed. A failed model call is retried by the outbox. */
@Component
class AssistTicketListener {

    private final AssistService assist;

    AssistTicketListener(AssistService assist) {
        this.assist = assist;
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(TicketCreated e) {
        TenantContext.callAs(e.tenantId(), () -> {
            assist.triage(e.ticketId());
            return null;
        });
    }
}
