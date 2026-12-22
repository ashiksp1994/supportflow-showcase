package com.supportflow.tickets;

import com.supportflow.audit.AuditLog;
import com.supportflow.audit.AuditRecord;
import com.supportflow.tenancy.TenantContext;
import com.supportflow.tickets.TicketEvents.Assigned;
import com.supportflow.tickets.TicketEvents.CsatSubmitted;
import com.supportflow.tickets.TicketEvents.PriorityChanged;
import com.supportflow.tickets.TicketEvents.StatusChanged;
import com.supportflow.tickets.TicketEvents.TicketCreated;
import com.supportflow.tickets.TicketEvents.TicketMerged;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

import java.util.UUID;

/** Glue: ticket changes → audit trail (RP-2). Messages aren't audited: the conversation is its own record. */
@Component
class TicketAuditTrail {

    private final AuditLog audit;

    TicketAuditTrail(AuditLog audit) {
        this.audit = audit;
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(TicketCreated e) {
        record(e.tenantId(), AuditRecord.of(e.requesterId(), "ticket.created", "ticket", e.ticketId(), "#" + e.number()));
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(StatusChanged e) {
        record(e.tenantId(), AuditRecord.of(e.actorId(), "ticket.status_changed", "ticket", e.ticketId(),
                "#" + e.number() + " " + e.from() + " -> " + e.to()));
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(PriorityChanged e) {
        record(e.tenantId(), AuditRecord.of(e.actorId(), "ticket.priority_changed", "ticket", e.ticketId(),
                "#" + e.number() + " " + e.from() + " -> " + e.to()));
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(Assigned e) {
        record(e.tenantId(), AuditRecord.of(e.actorId(), "ticket.assigned", "ticket", e.ticketId(),
                "#" + e.number() + " -> " + (e.assigneeId() == null ? "unassigned" : e.assigneeId())));
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(CsatSubmitted e) {
        record(e.tenantId(), AuditRecord.of(e.actorId(), "ticket.rated", "ticket", e.ticketId(), "#" + e.number() + " " + e.rating() + "/5"));
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(TicketMerged e) {
        record(e.tenantId(), AuditRecord.of(e.actorId(), "ticket.merged", "ticket", e.ticketId(), "#" + e.number() + " -> #" + e.intoNumber()));
    }

    private void record(UUID tenantId, AuditRecord record) {
        TenantContext.callAs(tenantId, () -> {
            audit.record(record);
            return null;
        });
    }
}
