package com.supportflow.identity;

import com.supportflow.identity.SetupProperties.Account;
import com.supportflow.tenancy.TenantContext;
import com.supportflow.web.Role;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;

/**
 * First start of an installation: creates the company and its admin accounts (in every environment), plus demo
 * accounts where enabled (dev). Later starts find the company and change nothing: accounts are then managed in the app.
 * With several Identity instances starting at once, the unique slug lets only one of them create it.
 */
@Component
@EnableConfigurationProperties(SetupProperties.class)
class InstallationSetup implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(InstallationSetup.class);

    private final SetupProperties setup;
    private final TenantService tenants;
    private final TenantRepository tenantRepository;
    private final AuthService auth;
    private final PasswordEncoder passwordEncoder;
    private final PlatformSettings settings;
    private final TransactionTemplate tx;
    private final UserAccountRepository users;
    private final ApplicationEventPublisher events;
    private final DemoProperties demo;
    private volatile @Nullable UUID companyId;

    InstallationSetup(SetupProperties setup, TenantService tenants, TenantRepository tenantRepository, AuthService auth,
                      PasswordEncoder passwordEncoder, PlatformSettings settings, TransactionTemplate tx,
                      UserAccountRepository users, ApplicationEventPublisher events, DemoProperties demo) {
        this.setup = setup;
        this.tenants = tenants;
        this.tenantRepository = tenantRepository;
        this.auth = auth;
        this.passwordEncoder = passwordEncoder;
        this.settings = settings;
        this.tx = tx;
        this.users = users;
        this.events = events;
        this.demo = demo;
    }

    /** The company's id; tenant-scoped code binds it (TenantContext) for requests without a user, e.g. the login page. */
    Optional<UUID> companyId() {
        if (companyId == null) { // never changes once created: look it up once
            companyId = tenantRepository.findBySlug(setup.companySlug()).map(t -> t.toInfo().id()).orElse(null);
        }
        return Optional.ofNullable(companyId);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (companyId().isEmpty()) {
            createCompany();
        } else {
            republish(companyId().get());
        }
        if (demo.enabled()) {
            markSharedAccounts(companyId().orElseThrow());
        }
    }

    /** Demo mode: the accounts whose passwords the Help page shows. On every start, so turning demo mode on works later too. */
    private void markSharedAccounts(UUID company) {
        TenantContext.callAs(company, () -> tx.execute(status -> {
            demo.sharedUsernames().forEach(name -> users.findByUsername(name).ifPresent(UserAccount::markShared));
            return null;
        }));
    }

    private void createCompany() {
        UUID id = UUID.randomUUID();
        TenantContext.callAs(id, () -> tx.execute(status -> {
            tenants.create(id, setup.companySlug(), setup.companyName());
            create(setup.superAdmin(), "super-admin", "Super Admin", Role.SUPER_ADMIN, null);
            create(setup.platformAdmin(), "platform-admin", "Platform Admin", Role.PLATFORM_ADMIN, null);
            create(setup.ticketAdmin(), "ticket-admin", "Ticket Admin", Role.TENANT_ADMIN, null);
            if (setup.demoUsers()) {
                create(new Account("agent", "agent@supportflow.local", "Priya Agent", null), "agent", "Priya Agent", Role.AGENT, setup.demoPassword());
                create(new Account("supervisor", "supervisor@supportflow.local", "Sam Supervisor", null), "supervisor", "Sam Supervisor", Role.SUPERVISOR, setup.demoPassword());
                create(new Account("customer", "customer@supportflow.local", "Chris Customer", null), "customer", "Chris Customer", Role.CUSTOMER, setup.demoPassword());
            }
            settings.createDefaults(id, setup.companyName()); // plain SQL: after the JPA writes above are flushed
            return null;
        }));
        log.info("Created company '{}' and its admin accounts", setup.companyName());
        companyId = id;
    }

    /**
     * Every start sends the current users and settings again. Their topics are compacted (Kafka keeps the newest per
     * key), so repeats cost nothing, and a broker that lost its data (dev Kafka has no volume) or a service added later
     * (Integration) still gets the full picture. ponytail: one message per user per start; fine for thousands of users.
     */
    private void republish(UUID company) {
        TenantContext.callAs(company, () -> tx.execute(status -> {
            users.findAllByOrderByNameAsc().forEach(u -> events.publishEvent(
                    new IdentityEvents.UserUpserted(u.tenantId(), u.id(), u.username(), u.email(), u.name(), u.role())));
            settings.republish(company);
            return null;
        }));
    }

    private void create(Account account, String defaultUsername, String defaultName, Role role, @Nullable String fallbackPassword) {
        String username = account.username() != null ? account.username() : defaultUsername;
        String password = account.password() != null ? account.password() : fallbackPassword;
        if (password == null) {
            password = Tokens.newToken().substring(0, 20);
            // Shown once, so a fresh production installation can be entered; change it right away in the app.
            log.warn("No password configured for '{}': generated one: {}", username, password);
        }
        // Admins have no email unless one is configured; the demo users pass one.
        auth.createUser(username, account.email(), account.name() != null ? account.name() : defaultName,
                passwordEncoder.encode(password), role, false);
    }
}
