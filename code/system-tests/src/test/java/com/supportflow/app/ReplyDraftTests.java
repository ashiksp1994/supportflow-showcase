package com.supportflow.app;

import com.jayway.jsonpath.JsonPath;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.testcontainers.kafka.KafkaContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static com.supportflow.app.Api.uniqueSlug;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** AI-2: drafts published on supportflow.ai (by the Python AI Intelligence service) reach the agent. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ReplyDraftTests {

    @Autowired
    MockMvcTester mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    KafkaContainer kafka;

    @Test
    void aDraftIsStoredOnceShownToStaffAndDecidedOnce() {
        Api api = new Api(mvc, jdbc);
        String slug = uniqueSlug("draft");
        Api.Session admin = api.signupTenant(slug, "admin@" + slug + ".test");
        Api.Session agent = api.addUser(admin, "AGENT", "priya@" + slug + ".test");
        Api.Session chris = api.addUser(admin, "CUSTOMER", "chris@" + slug + ".test");
        String ticketId = JsonPath.read(Api.body(api.postJson("/api/tickets", """
                {"subject":"Refund","description":"Where is my refund?"}""", chris.accessToken())), "$.id");
        String tenantId = jdbc.queryForObject("select tenant_id from tickets where id = ?", String.class, UUID.fromString(ticketId));
        String article = UUID.randomUUID().toString();
        String event = """
                {"tenantId":"%s","ticketId":"%s","triggerId":"%s","outcome":"DRAFTED",
                 "reply":"Refunds take 5-10 business days [1].",
                 "citations":[{"n":1,"articleId":"%s","title":"Refunds","heading":"Policy"}],
                 "model":"groq-test","inputTokens":300,"outputTokens":40,"at":"2026-12-10T10:00:00Z"}"""
                .formatted(tenantId, ticketId, ticketId, article);

        try (var producer = new KafkaProducer<String, String>(Map.of("bootstrap.servers", kafka.getBootstrapServers()),
                new StringSerializer(), new StringSerializer())) {
            for (int i = 0; i < 2; i++) { // delivered twice: stored once
                var record = new ProducerRecord<>("supportflow.ai", ticketId, event);
                record.headers().add("eventType", "ReplyDraftSuggested".getBytes(StandardCharsets.UTF_8));
                producer.send(record);
            }
        }

        String url = "/api/tickets/" + ticketId + "/reply-draft";
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(api.get(url, agent.accessToken())).hasStatusOk());
        var draft = api.get(url, agent.accessToken());
        assertThat(draft).bodyJson().extractingPath("$.reply").isEqualTo("Refunds take 5-10 business days [1].");
        assertThat(draft).bodyJson().extractingPath("$.citations[0].articleId").isEqualTo(article);
        assertThat(draft).bodyJson().extractingPath("$.status").isEqualTo("SUGGESTED");
        assertThat(api.get(url, chris.accessToken())).as("customers never see AI suggestions").hasStatus(403);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(
                jdbc.queryForObject("select count(*) from reply_drafts where ticket_id = ?", Integer.class, UUID.fromString(ticketId))).isEqualTo(1));
        assertThat(api.get("/api/ai/usage", admin.accessToken())).bodyJson()
                .extractingPath("$.lines[?(@.feature == 'reply-draft')].inputTokens").asArray().containsExactly(300);

        String decide = url + "/" + JsonPath.read(Api.body(draft), "$.id") + "/decision";
        assertThat(api.postJson(decide, """
                {"decision":"USED"}""", agent.accessToken())).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("USED");
        assertThat(api.postJson(decide, """
                {"decision":"DISMISSED"}""", agent.accessToken())).hasStatus(409);
        assertThat((java.util.List<String>) JsonPath.read(Api.body(api.get("/api/audit-entries?category=ai", admin.accessToken())), "$.items[*].action"))
                .as("RP-2: decisions on AI suggestions are audited").containsExactly("ai.draft.used");
    }
}
