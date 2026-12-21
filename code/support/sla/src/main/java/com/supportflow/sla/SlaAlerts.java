package com.supportflow.sla;

import com.supportflow.audit.AuditLog;
import com.supportflow.audit.AuditRecord;
import com.supportflow.web.Role;
import com.supportflow.directory.Person;
import com.supportflow.directory.UserDirectory;
import com.supportflow.notifications.EmailSender;
import com.supportflow.sla.SlaEvents.SlaAtRisk;
import com.supportflow.sla.SlaEvents.SlaBreached;
import com.supportflow.tenancy.TenantContext;
import com.supportflow.tickets.TicketService;
import com.supportflow.tickets.TicketService.TicketRef;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * SL-3: who hears about a deadline. At risk → the assignee (or, if nobody owns it, supervisors and admins).
 * Breached → the assignee AND supervisors/admins, and an audit entry for SLA compliance reporting.
 */
@Component
class SlaAlerts {

    private static final Set<Role> LEADS = Set.of(Role.SUPERVISOR, Role.TENANT_ADMIN);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

    private final TicketService tickets;
    private final UserDirectory users;
    private final EmailSender email;
    private final AuditLog audit;
    private final String webBaseUrl;

    SlaAlerts(TicketService tickets, UserDirectory users, EmailSender email, AuditLog audit,
              @Value("${supportflow.web.base-url}") String webBaseUrl) {
        this.tickets = tickets;
        this.users = users;
        this.email = email;
        this.audit = audit;
        this.webBaseUrl = webBaseUrl;
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(SlaAtRisk e) {
        TenantContext.callAs(e.tenantId(), () -> {
            tickets.findRef(e.ticketId()).ifPresent(ticket -> {
                List<Person> to = ticket.assigneeId() != null ? user(ticket.assigneeId()) : leads();
                send(to, "At risk: #%d %s".formatted(ticket.number(), ticket.subject()), ticket,
                        "is at risk of missing its %s deadline (%s)".formatted(label(e.kind()), TIME.format(e.dueAt())));
            });
            return null;
        });
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(SlaBreached e) {
        TenantContext.callAs(e.tenantId(), () -> {
            audit.record(AuditRecord.of(null, "sla.breached", "ticket", e.ticketId(), "#" + e.ticketNumber() + " " + label(e.kind())));
            tickets.findRef(e.ticketId()).ifPresent(ticket -> {
                List<Person> to = new ArrayList<>(leads());
                if (ticket.assigneeId() != null) {
                    user(ticket.assigneeId()).stream().filter(u -> !to.contains(u)).forEach(to::add);
                }
                send(to, "Breached: #%d %s".formatted(ticket.number(), ticket.subject()), ticket,
                        "missed its %s deadline (%s)".formatted(label(e.kind()), TIME.format(e.dueAt())));
            });
            return null;
        });
    }

    private void send(List<Person> recipients, String subject, TicketRef ticket, String what) {
        for (Person user : recipients) {
            if (user.email() == null) {
                continue; // admin accounts have no email
            }
            email.send(user.email(), subject, """
                    Hi %s,

                    Ticket #%d "%s" %s.

                    Open it: %s/tickets/%s
                    """.formatted(user.name(), ticket.number(), ticket.subject(), what, webBaseUrl, ticket.id()));
        }
    }

    private List<Person> user(UUID id) {
        return users.findById(id).stream().toList();
    }

    private List<Person> leads() {
        return users.listUsers().stream().filter(u -> LEADS.contains(u.role())).toList();
    }

    private static String label(SlaKind kind) {
        return kind == SlaKind.FIRST_RESPONSE ? "first response" : "resolution";
    }
}
