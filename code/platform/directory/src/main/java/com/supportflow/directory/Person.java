package com.supportflow.directory;

import com.supportflow.web.CustomerTier;
import org.jspecify.annotations.Nullable;
import com.supportflow.web.Role;

import java.util.UUID;

/** A user as other services know them: enough to show a name, check a role, or send an email. */
public record Person(UUID id, String username, @Nullable String email, String name, Role role, CustomerTier tier) {

    public boolean isStaff() {
        return role.isStaff();
    }
}
