package com.supportflow.identity;

import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import com.supportflow.web.CustomerTier;
import com.supportflow.web.Role;
import com.supportflow.web.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** Authenticated endpoints. The tenant is already bound by TenantBindingFilter from the JWT. */
@RestController
class UserController {

    record NewUserRequest(
            @NotBlank @Size(max = 200) String name,
            /** Help-desk people only (clients, agents, supervisors): their contact address. Admins have none. */
            @Nullable @Email @Size(max = 320) String email,
            @NotNull Role role,
            /** Required for admins. Agents and supervisors may have one (defaults to the email); clients sign in with their email. */
            @Nullable @Pattern(regexp = "^[a-zA-Z0-9][a-zA-Z0-9._@+-]{2,99}$") String username) {
    }

    record TierRequest(@NotNull CustomerTier tier) {
    }

    record SuspendRequest(boolean suspended) {
    }

    private final UserService users;

    UserController(UserService users) {
        this.users = users;
    }

    @GetMapping("/api/me")
    UserView getMe(@AuthenticationPrincipal CurrentUser user) {
        return users.findById(user.id())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    /** GDPR Art. 15/20: the account part of "Download my data". */
    @GetMapping("/api/me/data")
    UserService.AccountData exportMyData(@AuthenticationPrincipal CurrentUser user) {
        return users.exportData(user.id());
    }

    /** GDPR Art. 17: "Delete my account". */
    @DeleteMapping("/api/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteMe(@AuthenticationPrincipal CurrentUser user) {
        erase(user, user.id());
    }

    /** GDPR Art. 17 on someone's request, by their admin (or the super admin). */
    @DeleteMapping("/api/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'TENANT_ADMIN')")
    void deleteUser(@AuthenticationPrincipal CurrentUser admin, @PathVariable UUID id) {
        erase(admin, id);
    }

    private void erase(CurrentUser actor, UUID id) {
        UserView target = users.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (!UserService.mayErase(actor, target)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can't delete this account");
        }
        users.erase(actor.id(), id);
    }

    @GetMapping("/api/users")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'TENANT_ADMIN', 'SUPERVISOR')")
    List<UserView> listUsers() {
        return users.listUsers();
    }

    @PostMapping("/api/users")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'TENANT_ADMIN')")
    UserService.NewUser createUser(@AuthenticationPrincipal CurrentUser admin, @Valid @RequestBody NewUserRequest req) {
        // Super admin: the admins who set up the platform and the help desk. Ticket admin: the help desk's people.
        boolean allowed = admin.role() == Role.SUPER_ADMIN
                ? req.role() == Role.PLATFORM_ADMIN || req.role() == Role.TENANT_ADMIN
                : req.role() == Role.AGENT || req.role() == Role.SUPERVISOR || req.role() == Role.CUSTOMER;
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can't create " + req.role() + " accounts");
        }
        boolean adminAccount = req.role() == Role.PLATFORM_ADMIN || req.role() == Role.TENANT_ADMIN;
        if (adminAccount && (blank(req.username()) || !blank(req.email()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Admin accounts have a username and no email");
        }
        if (!adminAccount && blank(req.email())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email is required");
        }
        return users.createUser(admin.id(), req.name(), adminAccount ? null : req.email(), req.username(), req.role());
    }

    @PutMapping("/api/users/{id}/tier")
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    UserView changeTier(@AuthenticationPrincipal CurrentUser admin, @PathVariable UUID id, @Valid @RequestBody TierRequest req) {
        return users.changeTier(admin.id(), id, req.tier());
    }

    /** OP-1 (operations console). */
    @PutMapping("/api/users/{id}/suspended")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    UserView suspend(@AuthenticationPrincipal CurrentUser admin, @PathVariable UUID id, @RequestBody SuspendRequest req) {
        return users.suspend(admin.id(), id, req.suspended());
    }

    @PostMapping("/api/users/{id}/sign-out")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    void signOutEverywhere(@AuthenticationPrincipal CurrentUser admin, @PathVariable UUID id) {
        users.revokeSessions(admin.id(), id);
    }

    private static boolean blank(@Nullable String value) {
        return value == null || value.isBlank();
    }

    /** Staff members, e.g. for an "assign to" picker. Any staff role may read it; customers may not. */
    @GetMapping("/api/staff")
    @PreAuthorize("hasAnyRole('AGENT', 'SUPERVISOR', 'TENANT_ADMIN')")
    List<UserView> listStaff() {
        return users.listUsers().stream().filter(u -> u.role().isStaff()).toList();
    }
}
