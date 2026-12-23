package com.supportflow.identity;

import com.supportflow.web.CustomerTier;
import com.supportflow.web.Role;
import org.jspecify.annotations.Nullable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.TenantId;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "user_accounts")
class UserAccount {

    @Id
    private UUID id = UUID.randomUUID();

    @TenantId // Hibernate sets this on insert and adds "where tenant_id = ?" to every query
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** Global, not per tenant: sign-in has no workspace field. Changes only when the account is erased. */
    @Column(nullable = false)
    private String username;

    @Column(nullable = false)
    private @Nullable String email;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    private boolean mustChangePassword;

    private int failedLogins;

    private @Nullable Instant lockedUntil;

    /** A demo account whose password is public: it can't be changed or reset. */
    private boolean shared;

    /** SL-1: clients only; decides their SLA targets. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CustomerTier tier = CustomerTier.STANDARD;

    /** OP-1: set by the super admin. A suspended account can't sign in (password or SSO) or refresh its session. */
    private boolean suspended;

    /** GDPR erasure (Art. 17): set once, with every personal field cleared. The row stays so tickets keep an author id. */
    private @Nullable Instant deletedAt;

    private byte @Nullable [] totpSecret;

    private boolean totpConfirmed;

    private @Nullable Long totpLastStep;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    @Version
    private Long version;

    protected UserAccount() {
    }

    UserAccount(String username, String email, String name, String passwordHash, Role role, boolean mustChangePassword) {
        this.username = username;
        this.mustChangePassword = mustChangePassword;
        this.email = email;
        this.name = name;
        this.passwordHash = passwordHash;
        this.role = role;
    }

    boolean isLocked(Instant now) {
        return lockedUntil != null && now.isBefore(lockedUntil);
    }

    void recordFailedLogin(int maxFailures, Duration lockFor, Instant now) {
        failedLogins++;
        if (failedLogins >= maxFailures) {
            lockedUntil = now.plus(lockFor);
            failedLogins = 0;
        }
    }

    void changePassword(String newHash) {
        passwordHash = newHash;
        mustChangePassword = false;
        recordSuccessfulLogin(); // proving control of the inbox also lifts a lockout
    }

    void recordSuccessfulLogin() {
        failedLogins = 0;
        lockedUntil = null;
    }

    void markShared() {
        shared = true;
        mustChangePassword = false;
    }

    /** A new secret to show once (enrolment); signing in with its first code confirms it. */
    byte[] startTotpEnrolment() {
        totpSecret = Totp.newSecret();
        totpConfirmed = false;
        totpLastStep = null;
        return totpSecret;
    }

    /** True once per valid code: the step is remembered, so the same code can't be replayed within its 90 seconds. */
    boolean acceptTotp(String code, Instant now) {
        if (totpSecret == null) return false;
        var step = Totp.verify(totpSecret, code, now);
        if (step.isEmpty() || (totpLastStep != null && step.getAsLong() <= totpLastStep)) return false;
        totpLastStep = step.getAsLong();
        totpConfirmed = true;
        return true;
    }

    /** For a demo sign-up of an existing account: the emailed code proves the inbox, then a new password is chosen. */
    void requirePasswordChange() {
        mustChangePassword = true;
        recordSuccessfulLogin();
    }

    UserView toView() {
        return new UserView(id, username, email, name, role, mustChangePassword, tier, suspended);
    }

    /** The user as other services' directories copy it (supportflow.users). */
    IdentityEvents.UserUpserted upserted() {
        return new IdentityEvents.UserUpserted(tenantId, id, username, email, name, role, tier);
    }

    void changeTier(CustomerTier next) {
        tier = next;
    }

    void suspend(boolean value) {
        suspended = value;
    }

    /**
     * Erasure: name, email, username, password and second factor are gone; the account can never sign in again.
     * Republishing upserted() afterwards overwrites the person's record on the compacted supportflow.users topic.
     */
    void erase(String unusablePasswordHash, Instant now) {
        username = "deleted-" + id;
        email = null;
        name = "Deleted user";
        passwordHash = unusablePasswordHash;
        mustChangePassword = false;
        shared = false;
        suspended = true;
        totpSecret = null;
        totpConfirmed = false;
        totpLastStep = null;
        deletedAt = now;
    }

    boolean deleted() { return deletedAt != null; }
    Instant createdAt() { return createdAt; }
    UUID id() { return id; }
    UUID tenantId() { return tenantId; }
    String passwordHash() { return passwordHash; }
    Role role() { return role; }
    String name() { return name; }
    @Nullable String email() { return email; }
    String username() { return username; }
    boolean mustChangePassword() { return mustChangePassword; }
    boolean shared() { return shared; }
    boolean suspended() { return suspended; }
    CustomerTier tier() { return tier; }
    boolean totpConfirmed() { return totpConfirmed; }
    byte @Nullable [] totpSecret() { return totpSecret; }
}
