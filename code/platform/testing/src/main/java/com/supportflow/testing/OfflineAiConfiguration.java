package com.supportflow.testing;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Used by tests and the Ticket service dev run. */
@TestConfiguration(proxyBeanMethods = false)
public class OfflineAiConfiguration {

    /**
     * Stand-in model while no real provider is configured (tests, offline dev). Answers triage questions
     * with fixed JSON and reports token usage, like a real model would.
     */
    @Bean
    @ConditionalOnProperty(name = "spring.ai.model.chat", havingValue = "none", matchIfMissing = true)
    ChatModel fakeChatModel() {
        return prompt -> {
            Matcher subject = Pattern.compile("Subject: (.*)").matcher(prompt.getContents());
            String summary = "Offline AI: " + (subject.find() ? subject.group(1) : "ticket");
            String json = """
                    {"summary":"%s","category":"BILLING","priority":"HIGH","reason":"Customer is blocked."}"""
                    .formatted(summary.replace("\"", "'"));
            return new ChatResponse(List.of(new Generation(new AssistantMessage(json))),
                    ChatResponseMetadata.builder().model("fake-model").usage(new DefaultUsage(120, 30)).build());
        };
    }
}
