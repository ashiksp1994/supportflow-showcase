package com.supportflow.web;

/**
 * SupportFlow runs for one company. Admin roles set it up; the help-desk roles work tickets.
 * <ul>
 *   <li>SUPER_ADMIN: creates platform admins and ticket admins.</li>
 *   <li>PLATFORM_ADMIN: company settings, branding, integration settings.</li>
 *   <li>TENANT_ADMIN ("ticket admin"): creates agents, supervisors and customers; help-desk settings (SLA).</li>
 *   <li>SUPERVISOR, AGENT: work tickets. CUSTOMER: raises tickets.</li>
 * </ul>
 */
public enum Role {
    CUSTOMER, AGENT, SUPERVISOR, TENANT_ADMIN, PLATFORM_ADMIN, SUPER_ADMIN;

    /** People who work tickets (they see every ticket and internal notes). */
    public boolean isStaff() {
        return this == AGENT || this == SUPERVISOR || this == TENANT_ADMIN;
    }

    /** Setup roles: no forced password change, and they don't take part in tickets. */
    public boolean isAdmin() {
        return this == PLATFORM_ADMIN || this == SUPER_ADMIN;
    }
}
