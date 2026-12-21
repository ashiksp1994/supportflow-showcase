package com.supportflow.web;

import java.util.UUID;

/**
 * The authenticated caller, built from the access token. Controllers get it with
 * {@code @AuthenticationPrincipal CurrentUser user}.
 */
public record CurrentUser(UUID id, UUID tenantId, Role role, String name) {

    /** Agents, supervisors and ticket admins: everyone who works tickets. */
    public boolean isStaff() {
        return role.isStaff();
    }
}
