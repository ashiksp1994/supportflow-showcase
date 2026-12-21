package com.supportflow.identity;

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
    private final ApplicationEventPublisher events;

    UserService(UserAccountRepository users, AuthService auth, PasswordEncoder passwordEncoder,
                PasswordResetRepository passwordResets, ApplicationEventPublisher events) {
        this.users = users;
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
        return users.findAllByOrderByNameAsc().stream().map(UserAccount::toView).toList();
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
