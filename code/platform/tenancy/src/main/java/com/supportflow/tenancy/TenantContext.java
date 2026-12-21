package com.supportflow.tenancy;

import java.util.Optional;
import java.util.UUID;

/**
 * The tenant the current code runs for. Bound with a Java 25 ScopedValue: immutable, automatically
 * unbound when the scope ends, and cheap on virtual threads (unlike ThreadLocal, nothing to clean up).
 *
 * <p>Bind it BEFORE a transaction starts: Hibernate reads the tenant once, when the session opens.
 */
public final class TenantContext {

    static final ScopedValue<UUID> CURRENT = ScopedValue.newInstance();

    private TenantContext() {
    }

    public static Optional<UUID> current() {
        return CURRENT.isBound() ? Optional.of(CURRENT.get()) : Optional.empty();
    }

    /** Runs {@code work} with the tenant bound. Checked exceptions from {@code work} pass straight through. */
    public static <T, X extends Throwable> T callAs(UUID tenantId, ScopedValue.CallableOp<? extends T, X> work) throws X {
        return ScopedValue.where(CURRENT, tenantId).call(work);
    }
}
