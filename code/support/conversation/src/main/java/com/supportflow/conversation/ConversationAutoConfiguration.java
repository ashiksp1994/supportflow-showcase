package com.supportflow.conversation;

import com.supportflow.conversation.ConversationEvents.MessagePosted;
import com.supportflow.events.EventRoute;
import com.supportflow.tenancy.TenancyAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;

@AutoConfiguration(after = TenancyAutoConfiguration.class)
@AutoConfigurationPackage
@ComponentScan
public class ConversationAutoConfiguration {

    /** Keyed by ticket, like supportflow.tickets: one ticket's messages stay in order. */
    @Bean
    EventRoute<MessagePosted> messageRoute() {
        return EventRoute.of(MessagePosted.class, "supportflow.conversations", e -> e.ticketId().toString());
    }
}
