package com.deepcommerce.platform.ownership;

import java.util.Optional;

/**
 * Request-scoped holder for the trusted transaction ownership scope.
 *
 * <p>The scope is populated only from verified identity / trusted gateway headers by
 * the web layer and cleared in a finally block after the request completes. Domain
 * code uses {@link #require()} when tenant context is mandatory.</p>
 */
public final class TransactionScopeContext {

    private static final ThreadLocal<TransactionScope> CURRENT = new ThreadLocal<>();

    private TransactionScopeContext() {
    }

    public static void set(TransactionScope scope) {
        if (scope == null || !scope.isValid()) {
            CURRENT.remove();
            return;
        }
        CURRENT.set(scope);
    }

    public static Optional<TransactionScope> get() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static TransactionScope require() {
        TransactionScope scope = CURRENT.get();
        if (scope == null || !scope.isValid()) {
            throw new IllegalStateException("A valid transaction scope is required for this operation");
        }
        return scope;
    }

    public static boolean isPresent() {
        TransactionScope scope = CURRENT.get();
        return scope != null && scope.isValid();
    }

    public static void clear() {
        CURRENT.remove();
    }
}
