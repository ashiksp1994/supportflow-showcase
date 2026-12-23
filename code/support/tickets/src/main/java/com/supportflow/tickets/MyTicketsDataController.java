package com.supportflow.tickets;

import com.supportflow.tickets.TicketViews.TicketDetail;
import com.supportflow.web.CurrentUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** GDPR Art. 15/20: the tickets part of "Download my data". Any signed-in person, about themselves only. */
@RestController
class MyTicketsDataController {

    private final TicketService tickets;

    MyTicketsDataController(TicketService tickets) {
        this.tickets = tickets;
    }

    @GetMapping("/api/me/tickets")
    List<TicketDetail> myTickets(@AuthenticationPrincipal CurrentUser user) {
        return tickets.exportFor(user);
    }
}
