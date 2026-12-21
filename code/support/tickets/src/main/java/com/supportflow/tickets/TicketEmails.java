package com.supportflow.tickets;

import com.supportflow.directory.UserDirectory;
import com.supportflow.notifications.EmailSender;
import com.supportflow.tenancy.TenantContext;
import com.supportflow.tickets.TicketEvents.MessagePosted;
import com.supportflow.tickets.TicketEvents.StatusChanged;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * TK-6: the customer gets an email when staff reply. The email has no reply text on purpose: the customer reads
 * it in the portal, signed in, so the thread never travels through inboxes it shouldn't.
 */
@Component
class TicketEmails {

    private final TicketService tickets;
    private final UserDirectory users;
    private final EmailSender email;
    private final String webBaseUrl;

    TicketEmails(TicketService tickets, UserDirectory users, EmailSender email,
                 @Value("${supportflow.web.base-url}") String webBaseUrl) {
        this.tickets = tickets;
        this.users = users;
        this.email = email;
        this.webBaseUrl = webBaseUrl;
    }

    /** RP-3: resolved → the customer is asked how it went (the rating form is on the ticket page). */
    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(StatusChanged e) {
        if (e.to() != TicketStatus.RESOLVED) {
            return;
        }
        TenantContext.callAs(e.tenantId(), () -> {
            tickets.findRef(e.ticketId()).ifPresent(ticket -> users.findById(ticket.requesterId())
                    .filter(customer -> customer.email() != null)
                    .ifPresent(customer -> email.send(customer.email(), "Resolved: [#%d] %s".formatted(ticket.number(), ticket.subject()), """
                            Hi %s,

                            Your ticket #%d "%s" has been resolved.

                            How did we do? Rate it from 1 to 5 here: %s/tickets/%s
                            If it isn't solved, just reply on the ticket and it opens again.
                            """.formatted(customer.name(), ticket.number(), ticket.subject(), webBaseUrl, ticket.id()))));
            return null;
        });
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    void on(MessagePosted e) {
        if (!e.byStaff() || e.internal()) {
            return; // internal notes never notify the customer
        }
        TenantContext.callAs(e.tenantId(), () -> {
            tickets.findRef(e.ticketId()).ifPresent(ticket -> users.findById(ticket.requesterId()).ifPresent(customer -> {
                String author = users.findById(e.authorId()).map(u -> u.name()).orElse("Our team");
                email.send(customer.email(), "Re: [#%d] %s".formatted(ticket.number(), ticket.subject()), """
                        Hi %s,

                        %s replied to your ticket #%d "%s".

                        Read and answer it here: %s/tickets/%s
                        """.formatted(customer.name(), author, ticket.number(), ticket.subject(), webBaseUrl, ticket.id()));
            }));
            return null;
        });
    }
}
