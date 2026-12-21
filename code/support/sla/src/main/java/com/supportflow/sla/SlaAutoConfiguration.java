package com.supportflow.sla;

import com.supportflow.tickets.TicketsAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import com.supportflow.events.EventRoute;
import com.supportflow.sla.SlaEvents.SlaOutcome;

@AutoConfiguration(after = TicketsAutoConfiguration.class)
@AutoConfigurationPackage
@ComponentScan
public class SlaAutoConfiguration {

    @Bean
    EventRoute<SlaOutcome> slaOutcomeRoute() {
        return EventRoute.of(SlaOutcome.class, "supportflow.sla", e -> e.ticketId().toString());
    }
}
