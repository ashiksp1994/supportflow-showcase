package com.supportflow.identity;

import org.jspecify.annotations.Nullable;
import com.supportflow.web.CustomerTier;
import com.supportflow.web.Role;

import java.util.Map;
import java.util.UUID;

/**
 * Facts the identity module publishes. Other modules react to them without identity knowing they exist.
 * Published inside the transaction; with Spring Modulith's event registry they are stored with it
 * (transactional outbox), so a listener that fails or a crash doesn't lose them.
 * Never put secrets in events: they are persisted as JSON.
 */
public final class IdentityEvents {

    private IdentityEvents() {
    }

    /** Security-relevant facts, sent to Kafka (supportflow.identity, keyed by tenant) for the audit trail. */
    public sealed interface IdentityEvent {
        UUID tenantId();
    }

    /**
     * The current state of a user, for other services' user directories (supportflow.users, compacted, keyed by user:
     * Kafka keeps the newest per user, so a new service reads the topic from the start and has every user).
     * Personal data (email) by design: services that email people need it. tier: SL-1 (clients; STANDARD otherwise).
     */
    public record UserUpserted(UUID tenantId, UUID userId, String username, @Nullable String email, String name, Role role,
                               CustomerTier tier) {
    }

    public record UserRegistered(UUID tenantId, UUID userId, String username, Role role) implements IdentityEvent {
    }

    /** ip and userAgent: for the owner's security alerts. */
    public record LoginSucceeded(UUID tenantId, UUID userId, String username, Role role, String ip, String userAgent) implements IdentityEvent {
    }

    public record LoginFailed(UUID tenantId, String username, boolean accountLocked, String ip) implements IdentityEvent {
    }

    /** Demo mode. Stays inside Identity (IdentityEmails). No code in it: the code is made when the email goes out. */
    public record DemoCodeRequested(UUID tenantId, UUID codeId, String email) {
    }

    /** Demo mode: a visitor proved their email and is signed in (newAccount = first time). For the owner's alerts. */
    public record DemoSignupVerified(UUID tenantId, UUID userId, String email, Role role, boolean newAccount,
                                     String ip, String userAgent) {
    }

    /** Stays inside Identity (IdentityEmails). Carries no token: it is minted when the email goes out. */
    public record PasswordResetRequested(UUID tenantId, UUID resetId, String email, String name) {
    }

    /**
     * The company's settings as saved (supportflow.platform, compacted, keyed by company): services that need a setting
     * (e.g. Integration: webhook URL, inbound address) keep a copy instead of calling Identity. Never secrets.
     */
    public record PlatformSettingsChanged(UUID tenantId, String companyName, @Nullable String supportEmail, String timeZone,
                                          Map<String, String> integrations) {
    }

    /** An admin created an account (RP-2: who added whom). */
    public record AccountCreated(UUID tenantId, UUID actorId, UUID userId, String username, Role role) implements IdentityEvent {
    }

    /** The platform admin saved the company settings (the values travel on supportflow.platform, not here). */
    public record PlatformSettingsSaved(UUID tenantId, UUID actorId) implements IdentityEvent {
    }

    public record PasswordChanged(UUID tenantId, UUID userId) implements IdentityEvent {
    }

    public record RefreshTokenReuseDetected(UUID tenantId, UUID userId) implements IdentityEvent {
    }

    /** OP-1: the super admin suspended (or reactivated) an account. Suspending also signs it out everywhere. */
    public record AccountSuspended(UUID tenantId, UUID actorId, UUID userId, String username, boolean suspended) implements IdentityEvent {
    }

    /**
     * GDPR erasure: the account was anonymised (by the person or an admin). formerUsername only so the audit trail can
     * remove details that named the person; this topic keeps messages for days, not forever.
     */
    public record AccountDeleted(UUID tenantId, UUID actorId, UUID userId, String formerUsername) implements IdentityEvent {
    }

    /** OP-1: the super admin revoked every session of an account ("sign out everywhere"). */
    public record SessionsRevoked(UUID tenantId, UUID actorId, UUID userId, String username) implements IdentityEvent {
    }

    /** SL-1: the ticket admin changed a client's tier (new tickets use it; open ones keep the tier they were opened with). */
    public record TierChanged(UUID tenantId, UUID actorId, UUID userId, String username, CustomerTier tier) implements IdentityEvent {
    }
}
