package com.deepcommerce.platform.security.identity;

import java.util.Optional;

/**
 * Request-scoped holder for the verified token identity. Set and cleared only by the
 * security filter chain; service and controller code read it for permission checks.
 */
public final class VerifiedIdentityContext {

    private static final ThreadLocal<VerifiedIdentity> CURRENT = new ThreadLocal<>();

    private VerifiedIdentityContext() {
    }

    public static void set(VerifiedIdentity identity) {
        if (identity == null) {
            CURRENT.remove();
            return;
        }
        CURRENT.set(identity);
    }

    public static Optional<VerifiedIdentity> get() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static void clear() {
        CURRENT.remove();
    }
}
