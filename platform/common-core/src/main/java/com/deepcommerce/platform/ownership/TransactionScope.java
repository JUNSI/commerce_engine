package com.deepcommerce.platform.ownership;

import java.util.Objects;

/** The independent business identities pinned to a transaction. */
public record TransactionScope(
        TenantId tenantId,
        MaisonId maisonId,
        MarketId marketId,
        SellingLegalEntityId sellingLegalEntityId) {

    public TransactionScope {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(maisonId, "maisonId");
        Objects.requireNonNull(marketId, "marketId");
        Objects.requireNonNull(sellingLegalEntityId, "sellingLegalEntityId");
    }

    public record TenantId(String value) {
        public TenantId {
            requireIdentifier(value, "tenantId");
        }
    }

    public record MaisonId(String value) {
        public MaisonId {
            requireIdentifier(value, "maisonId");
        }
    }

    public record MarketId(String value) {
        public MarketId {
            requireIdentifier(value, "marketId");
        }
    }

    public record SellingLegalEntityId(String value) {
        public SellingLegalEntityId {
            requireIdentifier(value, "sellingLegalEntityId");
        }
    }

    private static void requireIdentifier(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || !value.strip().equals(value) || value.codePointCount(0, value.length()) > 64) {
            throw new IllegalArgumentException(name + " must contain 1 to 64 characters without surrounding whitespace");
        }
    }
}
