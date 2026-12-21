package com.supportflow.assist;

import com.supportflow.aigateway.AiGatewayAutoConfiguration;
import com.supportflow.events.EventRoute;
import com.supportflow.tickets.TicketsAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;

@AutoConfiguration(after = {TicketsAutoConfiguration.class, AiGatewayAutoConfiguration.class})
@AutoConfigurationPackage
@ComponentScan
public class AssistAutoConfiguration {

    @Bean
    EventRoute<AiActionEvents.AiActionApplied> aiActionRoute() {
        return EventRoute.of(AiActionEvents.AiActionApplied.class, "supportflow.ai-actions", e -> e.ticketId().toString());
    }
}
