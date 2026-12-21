package com.supportflow.tickets;

import com.supportflow.files.FilesAutoConfiguration;
import com.supportflow.directory.DirectoryAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import com.supportflow.events.EventRoute;
import com.supportflow.tickets.TicketEvents.TicketEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;

@AutoConfiguration(after = {DirectoryAutoConfiguration.class, FilesAutoConfiguration.class})
@AutoConfigurationPackage
@ComponentScan
public class TicketsAutoConfiguration {

    /** All ticket events share one topic keyed by ticket id, so one ticket's events arrive in order. */
    @Bean
    EventRoute<TicketEvent> ticketEventRoute() {
        return EventRoute.of(TicketEvent.class, "supportflow.tickets", e -> e.ticketId().toString());
    }
}
