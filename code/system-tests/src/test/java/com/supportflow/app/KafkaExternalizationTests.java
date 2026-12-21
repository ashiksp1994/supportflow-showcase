package com.supportflow.app;

import org.springframework.jdbc.core.JdbcTemplate;
import com.jayway.jsonpath.JsonPath;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.testcontainers.kafka.KafkaContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.supportflow.app.Api.uniqueSlug;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Ticket events leave on supportflow.tickets, messages on supportflow.conversations: both keyed by ticket id, readable by non-Java consumers. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class KafkaExternalizationTests {

    @Autowired
    MockMvcTester mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    KafkaContainer kafka;

    @Test
    void ticketAndMessageEventsArePublishedKeyedByTicket() {
        Api api = new Api(mvc, jdbc);
        String slug = uniqueSlug("kafka");
        Api.Session admin = api.signupTenant(slug, "admin@" + slug + ".test");
        Api.Session chris = api.addUser(admin, "CUSTOMER", "chris@" + slug + ".test");

        var opened = api.postJson("/api/tickets", """
                {"subject":"Kafka test","description":"Details"}""", chris.accessToken());
        String id = JsonPath.read(Api.body(opened), "$.id");
        String requestId = opened.getResponse().getHeader("X-Request-Id");
        assertThat(requestId).as("every response names its trace").matches("[0-9a-f]{32}");
        api.postJson("/api/tickets/" + id + "/messages", """
                {"body":"Any news?","internal":false}""", chris.accessToken());

        List<ConsumerRecord<String, String>> mine = new ArrayList<>();
        try (var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of("supportflow.tickets", "supportflow.conversations"));
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
                consumer.poll(Duration.ofMillis(200)).forEach(r -> {
                    if (id.equals(r.key())) {
                        mine.add(r);
                    }
                });
                assertThat(mine).hasSize(2);
            });
        }

        mine.sort(java.util.Comparator.comparing(r -> !r.topic().equals("supportflow.tickets"))); // two topics: no order between them
        assertThat(mine).extracting(r -> r.topic() + ":" + eventType(r))
                .containsExactly("supportflow.tickets:TicketCreated", "supportflow.conversations:MessagePosted");
        assertThat(mine.getFirst().headers().lastHeader("__TypeId__")).as("no Java class names on the wire").isNull();
        String created = mine.getFirst().value();
        assertThat((String) JsonPath.read(created, "$.ticketId")).isEqualTo(id);
        assertThat((String) JsonPath.read(created, "$.subject")).isEqualTo("Kafka test");
        assertThat((String) JsonPath.read(created, "$.tenantId")).isNotBlank();
        assertThat((String) JsonPath.read(created, "$.description")).as("event-carried text").isEqualTo("Details");
        assertThat((String) JsonPath.read(mine.get(1).value(), "$.body")).isEqualTo("Any news?");
        assertThat((String) JsonPath.read(created, "$.at")).as("ISO-8601 time, readable in any language").contains("T");
        // W3C trace context: version-traceId-spanId-flags. The event continues the trace of the request that caused
        // it, even though it waited in the outbox table and was sent after the commit.
        assertThat(header(mine.getFirst(), "traceparent")).as("same trace as the HTTP request")
                .startsWith("00-" + requestId + "-");
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        var header = record.headers().lastHeader(name);
        return header == null ? "(none)" : new String(header.value(), StandardCharsets.UTF_8);
    }

    private static String eventType(ConsumerRecord<?, ?> record) {
        return new String(record.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8);
    }
}
