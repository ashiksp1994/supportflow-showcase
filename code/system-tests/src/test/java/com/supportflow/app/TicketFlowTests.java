package com.supportflow.app;

import org.springframework.jdbc.core.JdbcTemplate;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.testcontainers.containers.GenericContainer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.supportflow.app.Api.uniqueSlug;
import static org.assertj.core.api.Assertions.assertThat;

/** Requirements TK-1..TK-5, end to end over HTTP against a real database and object storage. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TicketFlowTests {

    @Autowired
    MockMvcTester mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    GenericContainer<?> mailpit;

    Api api;
    String slug;
    Api.Session admin, agent, chris, dana;

    @BeforeEach
    void tenantWithStaffAndTwoCustomers() {
        api = new Api(mvc, jdbc);
        slug = uniqueSlug("tk");
        admin = api.signupTenant(slug, "admin@" + slug + ".test");
        agent = api.addUser(admin, "AGENT", "priya@" + slug + ".test");
        chris = api.addUser(admin, "CUSTOMER", "chris@" + slug + ".test");
        dana = api.addUser(admin, "CUSTOMER", "dana@" + slug + ".test");
    }

    @Test
    void customersOpenTicketsWithPerTenantNumbers() {
        assertThat(number(chris, openTicket(chris, "Login broken"))).isEqualTo(1);
        assertThat(number(dana, openTicket(dana, "Invoice wrong"))).isEqualTo(2);

        String other = uniqueSlug("tk");
        var otherAdmin = api.signupTenant(other, "admin@" + other + ".test");
        var outsider = api.addUser(otherAdmin, "CUSTOMER", "x@" + other + ".test");
        assertThat(number(outsider, openTicket(outsider, "Other tenant"))).as("numbering is per tenant").isEqualTo(1);
    }

    @Test
    void staffCannotOpenTicketsForThemselves() {
        assertThat(api.postJson("/api/tickets", """
                {"subject":"s","description":"d"}""", agent.accessToken())).hasStatus(403);
    }

    @Test
    void customersSeeOnlyTheirOwnTicketsStaffSeeAll() {
        String chrisTicket = openTicket(chris, "Chris's problem");
        openTicket(dana, "Dana's problem");

        assertThat(subjects(api.get("/api/tickets", chris.accessToken()))).containsExactly("Chris's problem");
        assertThat(subjects(api.get("/api/tickets", agent.accessToken()))).hasSize(2);
        assertThat(api.get("/api/tickets/" + chrisTicket, dana.accessToken())).as("not 403: don't reveal it exists").hasStatus(404);
    }

    @Test
    void internalNotesNeverReachTheCustomer() {
        String id = openTicket(chris, "Help");
        api.postJson("/api/tickets/" + id + "/messages", """
                {"body":"Customer seems angry, be careful","internal":true}""", agent.accessToken());
        api.postJson("/api/tickets/" + id + "/messages", """
                {"body":"We're on it!","internal":false}""", agent.accessToken());

        List<String> customerSees = JsonPath.read(Api.body(api.get("/api/tickets/" + id + "/messages", chris.accessToken())), "$[*].body");
        List<String> staffSees = JsonPath.read(Api.body(api.get("/api/tickets/" + id + "/messages", agent.accessToken())), "$[*].body");
        assertThat(customerSees).containsExactly("We're on it!");
        assertThat(staffSees).hasSize(2);

        assertThat(api.postJson("/api/tickets/" + id + "/messages", """
                {"body":"sneaky","internal":true}""", chris.accessToken())).hasStatus(403);
    }

    @Test
    void conversationDrivesTheStatus() {
        String id = openTicket(chris, "Help");
        assertThat(status(id)).isEqualTo("NEW");

        reply(agent, id, "Can you send a screenshot?");
        assertThat(status(id)).as("first staff reply").isEqualTo("OPEN");

        setStatus(agent, id, "PENDING");
        reply(chris, id, "Here it is");
        assertThat(status(id)).as("customer answered").isEqualTo("OPEN");

        setStatus(agent, id, "RESOLVED");
        reply(chris, id, "Still broken");
        assertThat(status(id)).as("customer reopened").isEqualTo("OPEN");

        setStatus(agent, id, "RESOLVED");
        setStatus(agent, id, "CLOSED");
        assertThat(api.postJson("/api/tickets/" + id + "/messages", """
                {"body":"hello?","internal":false}""", chris.accessToken())).hasStatus(409);
        assertThat(api.putJson("/api/tickets/" + id + "/status", """
                {"status":"OPEN"}""", agent.accessToken())).as("closed is final").hasStatus(409);
    }

    @Test
    void customersCannotChangeTicketFields() {
        String id = openTicket(chris, "Help");
        assertThat(api.putJson("/api/tickets/" + id + "/status", """
                {"status":"RESOLVED"}""", chris.accessToken())).hasStatus(403);
        assertThat(api.putJson("/api/tickets/" + id + "/priority", """
                {"priority":"URGENT"}""", chris.accessToken())).hasStatus(403);
    }

    @Test
    void assignmentRules() {
        String id = openTicket(chris, "Help");

        assertThat(api.putJson("/api/tickets/" + id + "/assignee", """
                {"assigneeId":"%s"}""".formatted(agent.userId()), agent.accessToken())).hasStatusOk();
        assertThat(status(id)).as("assigning opens it").isEqualTo("OPEN");

        assertThat(api.putJson("/api/tickets/" + id + "/assignee", """
                {"assigneeId":"%s"}""".formatted(admin.userId()), agent.accessToken()))
                .as("agents assign only themselves").hasStatus(403);
        assertThat(api.putJson("/api/tickets/" + id + "/assignee", """
                {"assigneeId":"%s"}""".formatted(chris.userId()), admin.accessToken()))
                .as("customers can't be assignees").hasStatus(400);
    }

    @Test
    void queueFiltersAndPaging() {
        String mine = openTicket(chris, "Assigned to me");
        openTicket(chris, "Nobody's");
        openTicket(dana, "Also nobody's");
        api.putJson("/api/tickets/" + mine + "/assignee", """
                {"assigneeId":"%s"}""".formatted(agent.userId()), agent.accessToken());

        assertThat(subjects(api.get("/api/tickets?assignee=me", agent.accessToken()))).containsExactly("Assigned to me");
        assertThat(subjects(api.get("/api/tickets?assignee=unassigned", agent.accessToken()))).hasSize(2);
        assertThat(subjects(api.get("/api/tickets?status=OPEN", agent.accessToken()))).containsExactly("Assigned to me");

        var page = api.get("/api/tickets?size=2&page=1", agent.accessToken());
        assertThat(page).bodyJson().extractingPath("$.totalItems").isEqualTo(3);
        assertThat(page).bodyJson().extractingPath("$.totalPages").isEqualTo(2);
        assertThat(subjects(page)).hasSize(1);
    }

    @Test
    void attachmentsFollowTicketAccess() throws Exception {
        String id = openTicket(chris, "Screenshot attached");
        byte[] content = "fake png bytes".getBytes(StandardCharsets.UTF_8);

        var slot = api.postJson("/api/tickets/" + id + "/attachments", """
                {"fileName":"screen.png","contentType":"image/png","sizeBytes":%d}""".formatted(content.length), chris.accessToken());
        assertThat(slot).hasStatus(201);
        String fileId = JsonPath.read(Api.body(slot), "$.fileId");
        String url = JsonPath.read(Api.body(slot), "$.url");
        int put = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "image/png")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(content)).build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        assertThat(put).isEqualTo(200);
        assertThat(api.postJson("/api/tickets/" + id + "/attachments/" + fileId + "/confirm", "", chris.accessToken())).hasStatusOk();

        assertThat(api.get("/api/tickets/" + id + "/attachments", agent.accessToken()))
                .bodyJson().extractingPath("$[0].fileName").isEqualTo("screen.png");
        assertThat(api.get("/api/tickets/" + id + "/attachments/" + fileId + "/download", agent.accessToken())).hasStatusOk();
        assertThat(api.get("/api/tickets/" + id + "/attachments", dana.accessToken())).as("other customer").hasStatus(404);

        String danaTicket = openTicket(dana, "Mine");
        assertThat(api.get("/api/tickets/" + danaTicket + "/attachments/" + fileId + "/download", dana.accessToken()))
                .as("file id from another ticket").hasStatus(404);
    }

    // ---- helpers ----

    @Test
    void duplicatesMergeIntoATicketOfTheSameCustomer() { // TK-8
        String first = openTicket(chris, "Can't sign in");
        String duplicate = openTicket(chris, "Sign-in broken");
        String danas = openTicket(dana, "Invoice question");
        long firstNumber = number(agent, first);
        String into = "{\"intoNumber\":" + firstNumber + "}";

        assertThat(api.postJson("/api/tickets/" + duplicate + "/merge", into, chris.accessToken())).as("staff only").hasStatus(403);
        assertThat(api.postJson("/api/tickets/" + danas + "/merge", into, agent.accessToken()))
                .as("another customer's ticket would leak through the merge note").hasStatus(409);
        assertThat(api.postJson("/api/tickets/" + first + "/merge", into, agent.accessToken())).hasStatus(400);
        assertThat(api.postJson("/api/tickets/" + duplicate + "/merge", "{\"intoNumber\":999999}", agent.accessToken())).hasStatus(404);

        var merged = api.postJson("/api/tickets/" + duplicate + "/merge", into, agent.accessToken());
        assertThat(merged).hasStatusOk();
        assertThat((String) JsonPath.read(Api.body(merged), "$.status")).isEqualTo("CLOSED");
        assertThat(((Number) JsonPath.read(Api.body(merged), "$.mergedIntoNumber")).longValue()).isEqualTo(firstNumber);

        // Conversation: the continuing ticket gets an internal note (staff only); the duplicate is closed for writing.
        api.awaitRow("select count(*) from messages where ticket_id = ?::uuid and internal", first);
        assertThat(Api.body(api.get("/api/tickets/" + first + "/messages", agent.accessToken()))).contains("was merged into this ticket");
        assertThat(Api.body(api.get("/api/tickets/" + first + "/messages", chris.accessToken()))).doesNotContain("merged");
        api.awaitRow("select count(*) from conversation_tickets where id = ?::uuid and status = 'CLOSED'", duplicate);
        assertThat(api.postJson("/api/tickets/" + duplicate + "/messages", """
                {"body":"Hello?","internal":false}""", chris.accessToken())).hasStatus(409);
        assertThat(api.postJson("/api/tickets/" + duplicate + "/merge", into, agent.accessToken())).as("already closed").hasStatus(409);
    }

    private String openTicket(Api.Session customer, String subject) {
        var result = api.postJson("/api/tickets", """
                {"subject":"%s","description":"Details for %s"}""".formatted(subject, subject), customer.accessToken());
        assertThat(result).hasStatus(201);
        return JsonPath.read(Api.body(result), "$.id");
    }

    private long number(Api.Session owner, String ticketId) {
        Number n = JsonPath.read(Api.body(api.get("/api/tickets/" + ticketId, owner.accessToken())), "$.number");
        return n.longValue();
    }

    private String status(String ticketId) {
        return JsonPath.read(Api.body(api.get("/api/tickets/" + ticketId, agent.accessToken())), "$.status");
    }

    private void reply(Api.Session who, String ticketId, String text) {
        assertThat(api.postJson("/api/tickets/" + ticketId + "/messages", """
                {"body":"%s","internal":false}""".formatted(text), who.accessToken())).hasStatus(201);
    }

    private void setStatus(Api.Session who, String ticketId, String status) {
        assertThat(api.putJson("/api/tickets/" + ticketId + "/status", """
                {"status":"%s"}""".formatted(status), who.accessToken())).hasStatusOk();
    }

    private static List<String> subjects(org.springframework.test.web.servlet.assertj.MvcTestResult result) {
        List<Map<String, Object>> items = JsonPath.read(Api.body(result), "$.items");
        return items.stream().map(i -> (String) i.get("subject")).toList();
    }
}
