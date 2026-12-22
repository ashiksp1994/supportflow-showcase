package com.supportflow.mcp;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Every tool call, for the audit trail: who (the person, not the assistant), which tool, which ticket. Never the text
 * they read or wrote: the API's own audit and the conversation keep that. Sent straight to Kafka (this server has no
 * database for an outbox). ponytail: at-most-once, a broker outage loses entries (logged); the outbox pattern if that matters.
 */
@Component
class ToolCalls {

    static final String TOPIC = "supportflow.mcp";

    record ToolCalled(String tenantId, String userId, String tool, @Nullable Long ticketNumber, String client, Instant at) {
    }

    private static final Logger log = LoggerFactory.getLogger(ToolCalls.class);
    private final KafkaTemplate<String, byte[]> kafka;
    private final JsonMapper json;

    ToolCalls(KafkaTemplate<String, byte[]> kafka, JsonMapper json) {
        this.kafka = kafka;
        this.json = json;
    }

    void record(Jwt caller, String tool, @Nullable Long ticketNumber) {
        var event = new ToolCalled(caller.getClaimAsString("tid"), caller.getSubject(), tool, ticketNumber,
                String.valueOf(caller.getClaims().getOrDefault("client_name", "unknown assistant")), Instant.now());
        var record = new ProducerRecord<String, byte[]>(TOPIC, caller.getSubject(), json.writeValueAsBytes(event));
        record.headers().add("eventType", "ToolCalled".getBytes(StandardCharsets.UTF_8));
        kafka.send(record).whenComplete((sent, error) -> {
            if (error != null) {
                log.warn("Audit event lost for {} by {}: {}", tool, caller.getSubject(), error.toString());
            }
        });
    }
}
