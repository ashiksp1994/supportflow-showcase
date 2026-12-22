package com.supportflow.identity;

import org.jspecify.annotations.Nullable;
import com.supportflow.web.CustomerTier;
import com.supportflow.web.Role;
import java.util.UUID;

/** Public, read-only view of a user, safe to return from APIs (no password hash, no lock state). */
public record UserView(UUID id, String username, @Nullable String email, String name, Role role, boolean mustChangePassword,
                       CustomerTier tier, boolean suspended) {
}
