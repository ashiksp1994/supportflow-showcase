package com.supportflow.app;

import com.jayway.jsonpath.JsonPath;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static com.supportflow.app.Api.uniqueSlug;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** AI-4 summaries and AP-1..3: proposals from the AI, applied by agents, approved by supervisors, per the admin's policy. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AiActionTests {

    @Autowired
    MockMvcTester mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    KafkaContainer kafka;

    @Test
    void proposalsAreAppliedOrApprovedPerPolicyAndNeverTwice() throws Exception {
        Api api = new Api(mvc, jdbc);
        String slug = uniqueSlug("actions");
        Api.Session admin = api.signupTenant(slug, "admin@" + slug + ".test");
        Api.Session agent = api.addUser(admin, "AGENT", "priya@" + slug + ".test");
        Api.Session sam = api.addUser(admin, "SUPERVISOR", "sam@" + slug + ".test");
        Api.Session kim = api.addUser(admin, "SUPERVISOR", "kim@" + slug + ".test");
        Api.Session chris = api.addUser(admin, "CUSTOMER", "chris@" + slug + ".test");
        String ticketId = JsonPath.read(Api.body(api.postJson("/api/tickets", """
                {"subject":"Outage","description":"Your service was down for 6 hours"}""", chris.accessToken())), "$.id");
        String tenantId = jdbc.queryForObject("select tenant_id from tickets where id = ?", String.class, UUID.fromString(ticketId));

        analyzed(tenantId, ticketId, ticketId, """
                [{"type":"SET_PRIORITY","priority":"URGENT","reason":"Outage","citations":[]},
                 {"type":"SERVICE_CREDIT","percent":15,"reason":"Outage policy",
                  "citations":[{"n":1,"articleId":"%s","title":"Credits","heading":"Outages"}]},
                 {"type":"ESCALATE","reason":"Long outage","citations":[]}]""".formatted(UUID.randomUUID()), 2);

        String url = "/api/tickets/" + ticketId + "/analysis";
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(api.get(url, agent.accessToken())).hasStatusOk());
        assertThat(api.get(url, chris.accessToken())).as("customers never see AI suggestions").hasStatus(403);
        String analysis = Api.body(api.get(url, agent.accessToken()));
        assertThat((String) JsonPath.read(analysis, "$.summary")).isEqualTo("Six hour outage; customer wants it fixed.");
        assertThat((List<String>) JsonPath.read(analysis, "$.actions[*].mode")).containsExactly("DIRECT", "APPROVAL", "APPROVAL");
        assertThat(jdbc.queryForObject("select count(*) from ai_actions where ticket_id = ?", Integer.class, UUID.fromString(ticketId)))
                .as("delivered twice, stored once").isEqualTo(3);
        String priority = JsonPath.read(analysis, "$.actions[0].id");
        String credit = JsonPath.read(analysis, "$.actions[1].id");
        String escalate = JsonPath.read(analysis, "$.actions[2].id");
        String actions = "/api/tickets/" + ticketId + "/ai-actions/";

        // DIRECT: runs at once, once.
        assertThat(api.postJson(actions + priority + "/apply", "{}", agent.accessToken())).hasStatusOk()
                .bodyJson().extractingPath("$.status").isEqualTo("APPLIED");
        assertThat(api.get("/api/tickets/" + ticketId, agent.accessToken())).bodyJson().extractingPath("$.priority").isEqualTo("URGENT");
        assertThat(api.postJson(actions + priority + "/apply", "{}", agent.accessToken())).hasStatus(409);

        // APPROVAL: waits; only supervisors see the queue; of two supervisors deciding at once, exactly one wins.
        assertThat(api.postJson(actions + credit + "/apply", "{}", agent.accessToken())).hasStatusOk()
                .bodyJson().extractingPath("$.status").isEqualTo("WAITING_APPROVAL");
        assertThat(api.get("/api/approvals", agent.accessToken())).hasStatus(403);
        String queue = Api.body(api.get("/api/approvals", sam.accessToken()));
        assertThat((List<Integer>) JsonPath.read(queue, "$[*].ticketNumber")).hasSize(1);
        String approval = JsonPath.read(queue, "$[0].id");
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Callable<Integer>> both = new ArrayList<>();
            for (Api.Session supervisor : List.of(sam, kim)) {
                both.add(() -> api.postJson("/api/approvals/" + approval + "/decision", """
                        {"approve":true}""", supervisor.accessToken()).getResponse().getStatus());
            }
            List<Integer> statuses = new ArrayList<>();
            for (var f : pool.invokeAll(both)) statuses.add(f.get());
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        }
        assertThat(JsonPath.<String>read(Api.body(api.get(url, agent.accessToken())), "$.actions[1].status")).isEqualTo("APPLIED");
        assertThat(creditAnnounced(ticketId)).as("webhooks hear about the credit").contains("\"percent\":15");

        // Rejected: nothing happens to the ticket.
        api.postJson(actions + escalate + "/apply", "{}", agent.accessToken());
        String escalation = JsonPath.read(Api.body(api.get("/api/approvals", sam.accessToken())), "$[0].id");
        assertThat(api.postJson("/api/approvals/" + escalation + "/decision", """
                {"approve":false,"note":"I'll call them myself"}""", sam.accessToken())).hasStatusOk()
                .bodyJson().extractingPath("$.status").isEqualTo("REJECTED");
        assertThat(api.get("/api/tickets/" + ticketId, agent.accessToken())).bodyJson().extractingPath("$.assigneeId").isNull();

        // AP-3: the ticket admin decides; supervisors can't; a supervisor can't be skipped for escalations.
        String settings = "/api/settings/ai-actions/";
        assertThat(api.putJson(settings + "SET_PRIORITY", """
                {"mode":"OFF"}""", sam.accessToken())).hasStatus(403);
        assertThat(api.putJson(settings + "ESCALATE", """
                {"mode":"DIRECT"}""", admin.accessToken())).hasStatus(400);
        assertThat(api.putJson(settings + "SET_PRIORITY", """
                {"mode":"OFF"}""", admin.accessToken())).hasStatusOk();
        String next = UUID.randomUUID().toString();
        analyzed(tenantId, ticketId, next, """
                [{"type":"SET_PRIORITY","priority":"LOW","reason":"Fixed now","citations":[]},
                 {"type":"SERVICE_CREDIT","percent":15,"reason":"Outage policy","citations":[]}]""", 1);
        await().atMost(Duration.ofSeconds(20)).until(() -> jdbc.queryForObject(
                "select count(*) from ticket_analyses where trigger_id = ?", Integer.class, UUID.fromString(next)) == 1);
        String latest = Api.body(api.get(url, agent.accessToken()));
        assertThat((List<String>) JsonPath.read(latest, "$.actions[*].type")).as("the credit was granted already: not proposed again")
                .containsExactly("SET_PRIORITY");
        String off = JsonPath.read(latest, "$.actions[0].id");
        assertThat(api.postJson(actions + off + "/apply", "{}", agent.accessToken())).hasStatus(409);

        assertThat((List<String>) JsonPath.read(Api.body(api.get("/api/audit-entries?category=ai&size=50", admin.accessToken())), "$.items[*].action"))
                .as("RP-2: every step is audited").contains("ai.action.applied", "ai.action.requested", "ai.action.approved",
                        "ai.action.rejected", "ai.policy.changed");
    }

    private void analyzed(String tenantId, String ticketId, String triggerId, String actions, int times) {
        String event = """
                {"tenantId":"%s","ticketId":"%s","triggerId":"%s","summary":"Six hour outage; customer wants it fixed.",
                 "actions":%s,"model":"groq-test","inputTokens":500,"outputTokens":80,"at":"2026-12-11T10:00:00Z"}"""
                .formatted(tenantId, ticketId, triggerId, actions);
        try (var producer = new KafkaProducer<String, String>(Map.of("bootstrap.servers", kafka.getBootstrapServers()),
                new StringSerializer(), new StringSerializer())) {
            for (int i = 0; i < times; i++) {
                var record = new ProducerRecord<>("supportflow.ai", ticketId, event);
                record.headers().add("eventType", "TicketAnalyzed".getBytes(StandardCharsets.UTF_8));
                producer.send(record);
            }
        }
    }

    private String creditAnnounced(String ticketId) {
        try (var consumer = new KafkaConsumer<String, String>(Map.of("bootstrap.servers", kafka.getBootstrapServers(),
                "group.id", "test-" + UUID.randomUUID(), "auto.offset.reset", "earliest"), new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of("supportflow.ai-actions"));
            long end = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < end) {
                for (var r : consumer.poll(Duration.ofMillis(500))) {
                    if (r.key().equals(ticketId) && r.value().contains("SERVICE_CREDIT")) return r.value();
                }
            }
            return "";
        }
    }
}
