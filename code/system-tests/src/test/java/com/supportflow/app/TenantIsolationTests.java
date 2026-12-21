package com.supportflow.app;

import org.springframework.jdbc.core.JdbcTemplate;
import com.supportflow.identity.UserService;
import com.supportflow.tenancy.TenantContext;
import com.supportflow.identity.TenantService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.util.UUID;

import static com.supportflow.app.Api.uniqueSlug;
import static org.assertj.core.api.Assertions.assertThat;

/** Requirement ON-3 / NFR "Isolation": no tenant can ever see another tenant's data. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TenantIsolationTests {

    @Autowired
    MockMvcTester mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    UserService userService;
    @Autowired
    TenantService tenantService;

    @Test
    void adminsOnlySeeTheirOwnTenantsUsers() {
        Api api = new Api(mvc, jdbc);
        String a = uniqueSlug("a"), b = uniqueSlug("b");
        var adminA = api.signupTenant(a, "admin@a.test");
        var adminB = api.signupTenant(b, "admin@b.test");
        api.addUser(adminA, "CUSTOMER", "chris@a.test");

        assertThat(api.get("/api/users", adminA.accessToken()))
                .bodyJson().extractingPath("$[*].email").asArray().containsExactlyInAnyOrder("admin@a.test", "chris@a.test");
        assertThat(api.get("/api/users", adminB.accessToken()))
                .bodyJson().extractingPath("$[*].email").asArray().containsExactly("admin@b.test");
    }

    @Test
    void usernamesAreGlobalSoSignInNeedsNoWorkspace() {
        Api api = new Api(mvc, jdbc);
        String a = uniqueSlug("a"), b = uniqueSlug("b");
        var adminA = api.signupTenant(a, "admin@a.test");
        var adminB = api.signupTenant(b, "admin@b.test");
        String email = "chris@" + a + ".test";
        var chris = api.addUser(adminA, "CUSTOMER", email);

        assertThat(api.get("/api/me", Api.session(api.login(email, Api.PASSWORD)).accessToken()))
                .bodyJson().extractingPath("$.id").isEqualTo(chris.userId());
        // a customer's username is their email, so another workspace can't reuse it
        assertThat(api.createUser(adminB, "CUSTOMER", email)).hasStatus(409);
        assertThat(api.postJson("/api/auth/signup/tenant", """
                {"companyName":"X","username":"%s","email":"x@x.test","name":"X","password":"%s"}"""
                .formatted(a, Api.PASSWORD))).as("admin usernames too").hasStatus(409);
    }

    @Test
    void customersCannotListUsers() {
        Api api = new Api(mvc, jdbc);
        String slug = uniqueSlug("c");
        var admin = api.signupTenant(slug, "admin@c.test");
        var customer = api.addUser(admin, "CUSTOMER", "chris-" + slug + "@c.test");

        assertThat(api.get("/api/users", customer.accessToken())).hasStatus(403);
    }

    @Test
    void lookupsByIdAreFilteredByTenant() {
        Api api = new Api(mvc, jdbc);
        String a = uniqueSlug("a"), b = uniqueSlug("b");
        var adminA = api.signupTenant(a, "admin@a.test");
        api.signupTenant(b, "admin@b.test");
        UUID userOfA = UUID.fromString(adminA.userId());
        UUID tenantA = tenantService.findActiveBySlug(a).orElseThrow().id();
        UUID tenantB = tenantService.findActiveBySlug(b).orElseThrow().id();

        assertThat(TenantContext.callAs(tenantA, () -> userService.findById(userOfA))).isPresent();
        assertThat(TenantContext.callAs(tenantB, () -> userService.findById(userOfA))).isEmpty();
    }

    @Test
    void withNoTenantBoundNothingIsVisible() {
        new Api(mvc, jdbc).signupTenant(uniqueSlug("n"), "admin@n.test");

        assertThat(userService.listUsers()).isEmpty();
    }
}
