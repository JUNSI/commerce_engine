package com.deepcommerce.continuity;

import com.deepcommerce.platform.ownership.ScopeIdentifier;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** Effective, server-resolved slice of an authorized local release. No client-supplied policy. */
public record ContinuityPolicy(Scope scope, String releaseId, String policyId, Operation operation,
                               String source, Instant validFrom, Instant expiresAt, Duration maximumAge,
                               Mode mode, BigDecimal maximumAmount, int maximumQuantity) {
    public enum Operation { BROWSE_STOCK, RESERVE_STOCK, RISK_CHECK, PAYMENT }
    public enum Mode { STRICT, CACHED_DISPLAY, SAVE_BASKET, REQUEST_CONFIRMATION }

    /** Resource is the exact authorized SKU or opaque transaction target, never a wildcard. */
    public record Scope(String tenant, String maison, String market, String seller, String channel,
                        String owner, String node, String resource, String currency) {
        public Scope {
            if (!ScopeIdentifier.isTenant(tenant) || currency == null || !currency.matches("[A-Z]{3}")) {
                throw new IllegalArgumentException("Invalid tenant or currency");
            }
            exact(maison, market, seller, channel, owner, node, resource);
        }
        @Override public String toString() { return "Scope[redacted]"; }
    }

    public ContinuityPolicy {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(operation);
        Objects.requireNonNull(mode);
        exact(policyId, source);
        release(releaseId);
        if (!validFrom.isBefore(expiresAt) || maximumAge.isZero() || maximumAge.isNegative()
                || maximumAmount.signum() < 0 || maximumQuantity <= 0) {
            throw new IllegalArgumentException("Invalid policy limits");
        }
        if (mode != Mode.STRICT && !(operation == Operation.BROWSE_STOCK && mode == Mode.CACHED_DISPLAY)
                && !(operation == Operation.RESERVE_STOCK
                    && (mode == Mode.SAVE_BASKET || mode == Mode.REQUEST_CONFIRMATION))) {
            throw new IllegalArgumentException("Unsupported fallback for operation");
        }
    }

    static void exact(String... fields) {
        for (var field : fields) {
            if (!ScopeIdentifier.isExact(field)) throw new IllegalArgumentException("Exact identifier required");
        }
    }

    static void release(String id) {
        if (id == null || !id.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Missing pinned release");
    }
}
