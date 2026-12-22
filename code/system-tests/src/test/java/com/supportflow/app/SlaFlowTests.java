package com.supportflow.app;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.testcontainers.containers.GenericContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.supportflow.app.Api.uniqueSlug;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Requirements SL-1..SL-5 and TK-6. Clocks are driven by async listeners, so assertions wait. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SlaFlowTests {

    @Autowired
    MockMvcTester mvc;
    @Autowired
    GenericContainer<?> mailpit;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    javax.sql.DataSource dataSource;

    Api api;
    String slug;
    Api.Session admin, agent, chris;

    @BeforeEach
    void tenant() {
        api = new Api(mvc, new org.springframework.jdbc.core.JdbcTemplate(dataSource));
        slug = uniqueSlug("sla");
        admin = api.signupTenant(slug, "admin@" + slug + ".test");
        agent = api.addUser(admin, "AGENT", "priya@" + slug + ".test");
        chris = api.addUser(admin, "CUSTOMER", "chris@" + slug + ".test");
    }

    @Test
    void newTicketsGetBothClocksFromTheDefaultPolicy() {
        String id = openTicket();
        Instant created = Instant.parse(JsonPath.read(Api.body(api.get("/api/tickets/" + id, agent.accessToken())), "$.createdAt"));

        Map<String, Object> first = awaitTimer(id, "FIRST_RESPONSE", t -> "ON_TRACK".equals(t.get("state")));
        assertThat(Instant.parse((String) first.get("dueAt"))).isCloseTo(created.plus(Duration.ofHours(8)), within());
        assertThat(timer(id, "RESOLUTION").get("targetMinutes")).isEqualTo(3 * 24 * 60);

        assertThat(api.get("/api/sla/timers?ticketIds=" + id, chris.accessToken())).as("customers never see SLAs").hasStatus(403);
    }

    @Test
    void firstStaffReplyMeetsFirstResponse_pendingPausesTheClock() {
        String id = openTicket();
        awaitTimer(id, "FIRST_RESPONSE", t -> true);

        api.postJson("/api/tickets/" + id + "/messages", """
                {"body":"Note to self","internal":true}""", agent.accessToken());
        api.postJson("/api/tickets/" + id + "/messages", """
                {"body":"Looking into it","internal":false}""", agent.accessToken());
        awaitTimer(id, "FIRST_RESPONSE", t -> "MET".equals(t.get("state")));

        api.putJson("/api/tickets/" + id + "/status", """
                {"status":"PENDING"}""", agent.accessToken());
        awaitTimer(id, "RESOLUTION", t -> "PAUSED".equals(t.get("state")));

        api.postJson("/api/tickets/" + id + "/messages", """
                {"body":"Here's the info","internal":false}""", chris.accessToken()); // customer answers → OPEN
        awaitTimer(id, "RESOLUTION", t -> "ON_TRACK".equals(t.get("state")));
    }

    @Test
    void priorityChangeRetargets_policiesAreAdminOnly() {
        assertThat(api.putJson("/api/sla/policies", """
                [{"tier":"STANDARD","priority":"URGENT","firstResponseMinutes":15,"resolutionMinutes":120,"businessHours":false}]""", agent.accessToken())).hasStatus(403);
        assertThat(api.putJson("/api/sla/policies", """
                [{"tier":"STANDARD","priority":"URGENT","firstResponseMinutes":15,"resolutionMinutes":120,"businessHours":false}]""", admin.accessToken())).hasStatusOk();

        String id = openTicket();
        awaitTimer(id, "FIRST_RESPONSE", t -> true);
        api.putJson("/api/tickets/" + id + "/priority", """
                {"priority":"URGENT"}""", agent.accessToken());
        awaitTimer(id, "FIRST_RESPONSE", t -> Integer.valueOf(15).equals(t.get("targetMinutes")));
    }

    @Test
    void theClientsTierPicksTheTargets_openTicketsKeepTheTierTheyWereOpenedWith() {
        assertThat(api.putJson("/api/users/" + chris.userId() + "/tier", """
                {"tier":"ENTERPRISE"}""", agent.accessToken())).as("ticket admins only").hasStatus(403);
        assertThat(api.putJson("/api/users/" + agent.userId() + "/tier", """
                {"tier":"ENTERPRISE"}""", admin.accessToken())).as("clients only").hasStatus(404);
        assertThat(api.putJson("/api/users/" + chris.userId() + "/tier", """
                {"tier":"ENTERPRISE"}""", admin.accessToken())).hasStatusOk();
        api.awaitRow("select count(*) from directory_users where id = ?::uuid and tier = 'ENTERPRISE'", chris.userId());

        String id = openTicket();
        assertThat((String) JsonPath.read(Api.body(api.get("/api/tickets/" + id, agent.accessToken())), "$.tier")).isEqualTo("ENTERPRISE");
        // Default ENTERPRISE targets are a quarter of STANDARD's: NORMAL = 2 h first response.
        Map<String, Object> first = awaitTimer(id, "FIRST_RESPONSE", t -> true);
        assertThat(first.get("targetMinutes")).isEqualTo(120);
        assertThat(first.get("tier")).isEqualTo("ENTERPRISE");

        // Downgrading the client later doesn't move this ticket's promises: a priority change uses ENTERPRISE targets.
        api.putJson("/api/users/" + chris.userId() + "/tier", """
                {"tier":"STANDARD"}""", admin.accessToken());
        api.awaitRow("select count(*) from directory_users where id = ?::uuid and tier = 'STANDARD'", chris.userId());
        api.putJson("/api/tickets/" + id + "/priority", """
                {"priority":"URGENT"}""", agent.accessToken());
        awaitTimer(id, "FIRST_RESPONSE", t -> Integer.valueOf(15).equals(t.get("targetMinutes")));
        assertThat(awaitTimer(openTicket(), "FIRST_RESPONSE", t -> true).get("tier")).as("new tickets use the new tier").isEqualTo("STANDARD");
    }

    @Test
    void businessHoursPoliciesOnlyCountTheWorkingWeek() {
        assertThat(api.putJson("/api/sla/schedule", """
                {"timeZone":"Europe/Prague","days":["MONDAY"],"start":"09:00","end":"17:00"}""", agent.accessToken())).hasStatus(403);
        assertThat(api.putJson("/api/sla/schedule", """
                {"timeZone":"Mars/Olympus","days":["MONDAY"],"start":"09:00","end":"17:00"}""", admin.accessToken())).hasStatus(400);
        assertThat(api.putJson("/api/sla/schedule", """
                {"timeZone":"Europe/Prague","days":["MONDAY"],"start":"17:00","end":"09:00"}""", admin.accessToken())).hasStatus(400);
        // Opening hours: one hour on Wednesdays only, so the deadline is always a Wednesday between 10:00 and 11:00.
        assertThat(api.putJson("/api/sla/schedule", """
                {"timeZone":"Europe/Prague","days":["WEDNESDAY"],"start":"10:00","end":"11:00"}""", admin.accessToken())).hasStatusOk();
        api.putJson("/api/sla/policies", """
                [{"tier":"STANDARD","priority":"NORMAL","firstResponseMinutes":30,"resolutionMinutes":120,"businessHours":true}]""",
                admin.accessToken());

        String id = openTicket();
        Instant created = Instant.parse(JsonPath.read(Api.body(api.get("/api/tickets/" + id, agent.accessToken())), "$.createdAt"));
        Map<String, Object> first = awaitTimer(id, "FIRST_RESPONSE", t -> true);
        assertThat(first.get("businessHours")).isEqualTo(true);
        java.time.ZonedDateTime due = Instant.parse((String) first.get("dueAt")).atZone(java.time.ZoneId.of("Europe/Prague"));
        assertThat(due.getDayOfWeek()).isEqualTo(java.time.DayOfWeek.WEDNESDAY);
        assertThat(due.toLocalTime()).isBetween(java.time.LocalTime.of(10, 0), java.time.LocalTime.of(11, 0));
        assertThat(due.toInstant()).isAfter(created.plus(Duration.ofMinutes(29)));
        // RESOLUTION (120 working minutes = two Wednesdays) is at least a week later than FIRST_RESPONSE.
        assertThat(Instant.parse((String) timer(id, "RESOLUTION").get("dueAt"))).isAfter(due.toInstant().plus(Duration.ofDays(6)));
    }

    @Test
    void breachAlertsLeadsOnceAndIsAudited() {
        String id = openTicket();
        awaitTimer(id, "RESOLUTION", t -> true);
        // Time travel: pretend the deadline passed. The real scanner (every 1s in tests) does the rest.
        jdbc.sql("UPDATE sla_timers SET warn_at = now() - interval '1 hour', due_at = now() - interval '1 second' "
                        + "WHERE ticket_id = :id AND kind = 'RESOLUTION'")
                .param("id", UUID.fromString(id)).update();

        String mail = Mailpit.of(mailpit).awaitText("to:admin@" + slug + ".test subject:\"Breached\"");
        assertThat(mail).contains("missed its resolution deadline");
        awaitTimer(id, "RESOLUTION", t -> "BREACHED".equals(t.get("state")));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(
                Api.body(api.get("/api/audit-entries", admin.accessToken()))).contains("sla.breached"));

        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(5)).until(() -> true);
        String json = Api.body(api.get("/api/audit-entries", admin.accessToken()));
        List<String> breaches = JsonPath.read(json, "$.items[?(@.action == 'sla.breached')].action");
        assertThat(breaches).as("claimed once, even though the scanner keeps running").hasSize(1);
    }

    @Test
    void customerIsEmailedOnPublicRepliesOnly() throws InterruptedException {
        String id = openTicket();
        String chrisEmail = "chris@" + slug + ".test";
        api.postJson("/api/tickets/" + id + "/messages", """
                {"body":"internal only","internal":true}""", agent.accessToken());
        Thread.sleep(1500);
        assertThat(Mailpit.of(mailpit).countTo(chrisEmail)).as("internal notes are silent").isZero();

        api.postJson("/api/tickets/" + id + "/messages", """
                {"body":"We fixed it","internal":false}""", agent.accessToken());
        String mail = Mailpit.of(mailpit).awaitTextTo(chrisEmail);
        assertThat(mail).contains("Priya replied to your ticket").contains("/tickets/" + id).doesNotContain("We fixed it");
    }

    // ---- helpers ----

    private String openTicket() {
        return JsonPath.read(Api.body(api.postJson("/api/tickets", """
                {"subject":"Export broken","description":"Since this morning"}""", chris.accessToken())), "$.id");
    }

    private Map<String, Object> timer(String ticketId, String kind) {
        List<Map<String, Object>> timers = JsonPath.read(
                Api.body(api.get("/api/sla/timers?ticketIds=" + ticketId, agent.accessToken())), "$[?(@.kind == '" + kind + "')]");
        return timers.isEmpty() ? Map.of() : timers.getFirst();
    }

    private Map<String, Object> awaitTimer(String ticketId, String kind, java.util.function.Predicate<Map<String, Object>> ready) {
        return await().atMost(Duration.ofSeconds(10))
                .until(() -> timer(ticketId, kind), t -> !t.isEmpty() && ready.test(t));
    }

    private static org.assertj.core.data.TemporalUnitOffset within() {
        return org.assertj.core.api.Assertions.within(5, java.time.temporal.ChronoUnit.SECONDS);
    }
}
