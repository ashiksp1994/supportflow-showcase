package com.supportflow.identity;

import com.supportflow.web.CurrentUser;
import org.springframework.jdbc.core.simple.JdbcClient;

import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import com.supportflow.web.CustomerTier;
import com.supportflow.web.Role;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/** Public API for other modules: look up users of the current tenant. */
@Service
public class UserService {

    /** The one-time password is shown to the admin exactly once and never stored in clear. */
    public record NewUser(UserView user, String oneTimePassword) {
    }

    private final UserAccountRepository users;
    private final AuthService auth;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetRepository passwordResets;
    private final RefreshTokenRepository refreshTokens;
    private final ApplicationEventPublisher events;
    private final JdbcClient jdbc;

    UserService(UserAccountRepository users, AuthService auth, PasswordEncoder passwordEncoder,
                PasswordResetRepository passwordResets, RefreshTokenRepository refreshTokens, ApplicationEventPublisher events,
                JdbcClient jdbc) {
        this.users = users;
        this.jdbc = jdbc;
        this.refreshTokens = refreshTokens;
        this.auth = auth;
        this.passwordEncoder = passwordEncoder;
        this.passwordResets = passwordResets;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public Optional<UserView> findById(UUID id) {
        return users.findById(id).map(UserAccount::toView);
    }

    /** One query for many ids, e.g. to show author names on a page of tickets (avoids N+1 queries). */
    @Transactional(readOnly = true)
    public Map<UUID, UserView> findAllById(Collection<UUID> ids) {
        return users.findAllById(ids).stream()
                .collect(Collectors.toMap(UserAccount::id, UserAccount::toView));
    }

    @Transactional(readOnly = true)
    public List<UserView> listUsers() {
        return users.findAllByOrderByNameAsc().stream().filter(u -> !u.deleted()).map(UserAccount::toView).toList();
    }

    /** GDPR Art. 15/20: what Identity holds about this person (tickets and messages come from their own services). */
    public record AccountData(UserView account, Instant createdAt) {
    }

    @Transactional(readOnly = true)
    AccountData exportData(UUID userId) {
        UserAccount user = find(userId);
        return new AccountData(user.toView(), user.createdAt());
    }

    /**
     * GDPR Art. 17. The account is anonymised in place (tickets keep pointing at its id and show "Deleted user"),
     * every session and AI-assistant grant ends, and Identity's other traces of the person go: sign-up codes,
     * password resets, owner alerts naming them. The republished UserUpserted overwrites their record on the
     * compacted supportflow.users topic, so every service's directory forgets the name and email; AccountDeleted
     * lets the audit trail drop details that named them. Demo accounts (shared) can't be erased.
     */
    @Transactional
    void erase(UUID actorId, UUID userId) {
        UserAccount user = find(userId);
        if (user.shared()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Demo accounts can't be deleted");
        }
        if (user.deleted()) {
            return;
        }
        String formerUsername = user.username();
        @Nullable String formerEmail = user.email();
        Instant now = Instant.now();
        refreshTokens.revokeAllForUser(user.id(), now);
        jdbc.sql("delete from password_resets where user_id = ?").param(user.id()).update();
        if (formerEmail != null) {
            jdbc.sql("delete from email_codes where lower(email) = lower(?)").param(formerEmail).update();
        }
        jdbc.sql("delete from security_alerts where position(? in details) > 0").param(formerUsername).update();
        user.erase(passwordEncoder.encode(Tokens.newToken()), now);
        events.publishEvent(user.upserted());
        events.publishEvent(new IdentityEvents.AccountDeleted(user.tenantId(), actorId, user.id(), formerUsername));
    }

    /** Who may erase whom: people erase themselves (not admins: an installation must keep its admins); admins as in createUser. */
    static boolean mayErase(CurrentUser actor, UserView target) {
        if (actor.id().equals(target.id())) {
            return target.role() == Role.CUSTOMER || target.role() == Role.AGENT || target.role() == Role.SUPERVISOR;
        }
        return switch (actor.role()) {
            case SUPER_ADMIN -> target.role() != Role.SUPER_ADMIN;   // also handles requests to the data-protection contact
            case TENANT_ADMIN -> target.role() == Role.CUSTOMER || target.role() == Role.AGENT || target.role() == Role.SUPERVISOR;
            default -> false;
        };
    }

    /**
     * Admin adds a person and hands over the credentials. Customers sign in with their email;
     * staff may get a shorter username. Help-desk users must replace the one-time password at first sign-in.
     */
    @Transactional
    NewUser createUser(UUID adminId, String name, @Nullable String email, @Nullable String username, Role role) {
        // the controller guarantees: admins have a username, everyone else an email
        String handle = email != null && (role == Role.CUSTOMER || username == null || username.isBlank()) ? email : username;
        String oneTimePassword = Tokens.newToken().substring(0, 16); // 96 random bits
        // Admins keep the password they're given (shown once); everyone else must replace it at first sign-in.
        UserAccount user = auth.createUser(handle, email, name, passwordEncoder.encode(oneTimePassword), role, !role.isAdmin() && role != Role.TENANT_ADMIN);
        events.publishEvent(new IdentityEvents.AccountCreated(user.tenantId(), adminId, user.id(), user.username(), role));
        return new NewUser(user.toView(), oneTimePassword);
    }

    /** SL-1: the ticket admin sets a client's tier. New tickets use it; open tickets keep the tier they were opened with. */
    @Transactional
    UserView changeTier(UUID adminId, UUID userId, CustomerTier tier) {
        UserAccount user = users.findById(userId).filter(u -> u.role() == Role.CUSTOMER)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Client not found"));
        if (user.tier() != tier) {
            user.changeTier(tier);
            events.publishEvent(user.upserted());
            events.publishEvent(new IdentityEvents.TierChanged(user.tenantId(), adminId, user.id(), user.username(), tier));
        }
        return user.toView();
    }

    /**
     * OP-1: suspend (or reactivate) an account. Suspending also revokes every refresh token, so open sessions end when
     * their access token expires (minutes): services check tokens themselves and don't ask Identity on every request.
     */
    @Transactional
    UserView suspend(UUID adminId, UUID userId, boolean suspended) {
        if (adminId.equals(userId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You can't suspend your own account");
        }
        UserAccount user = find(userId);
        if (user.suspended() != suspended) {
            user.suspend(suspended);
            if (suspended) {
                refreshTokens.revokeAllForUser(user.id(), Instant.now());
            }
            events.publishEvent(new IdentityEvents.AccountSuspended(user.tenantId(), adminId, user.id(), user.username(), suspended));
        }
        return user.toView();
    }

    /** OP-1: "sign out everywhere" (a lost laptop, a shared computer): revokes every session of the account. */
    @Transactional
    void revokeSessions(UUID adminId, UUID userId) {
        UserAccount user = find(userId);
        refreshTokens.revokeAllForUser(user.id(), Instant.now());
        events.publishEvent(new IdentityEvents.SessionsRevoked(user.tenantId(), adminId, user.id(), user.username()));
    }

    private UserAccount find(UUID userId) {
        return users.findById(userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }

    /** Called by whoever sends the "reset your password" email. Empty if the request was already used or expired. */
    @Transactional
    public Optional<String> issuePasswordResetToken(UUID resetId) {
        return passwordResets.findById(resetId)
                .filter(r -> r.isUsable(Instant.now()))
                .map(r -> {
                    String token = Tokens.newToken();
                    r.issueToken(Tokens.hash(token));
                    return token;
                });
    }
}
