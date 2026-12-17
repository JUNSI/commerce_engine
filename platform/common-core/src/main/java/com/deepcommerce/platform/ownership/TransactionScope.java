package com.deepcommerce.platform.ownership;

import lombok.Builder;
import lombok.Value;

/** The independent business identities pinned to a transaction. */
@Value
public class TransactionScope {
    String tenantId;
    String maisonId;
    String marketId;
    String sellingEntityId;

    @Builder
    private TransactionScope(String tenantId, String maisonId, String marketId, String sellingEntityId) {
        this(new TenantId(tenantId), new MaisonId(maisonId), new MarketId(marketId),
                new SellingLegalEntityId(sellingEntityId));
    }

    public TransactionScope(TenantId tenant, MaisonId maison, MarketId market, SellingLegalEntityId seller) {
        this.tenantId = tenant.value();
        this.maisonId = maison.value();
        this.marketId = market.value();
        this.sellingEntityId = seller.value();
    }

    public TenantId tenantId() { return new TenantId(tenantId); }
    public MaisonId maisonId() { return new MaisonId(maisonId); }
    public MarketId marketId() { return new MarketId(marketId); }
    public SellingLegalEntityId sellingLegalEntityId() { return new SellingLegalEntityId(sellingEntityId); }

    /** Retained for existing callers. Construction validates all four identifiers. */
    public boolean isValid() {
        return ScopeIdentifier.isTenant(tenantId) && ScopeIdentifier.isExact(maisonId)
                && ScopeIdentifier.isExact(marketId) && ScopeIdentifier.isExact(sellingEntityId);
    }

    public record TenantId(String value) {
        public TenantId {
            if (!ScopeIdentifier.isTenant(value)) throw new IllegalArgumentException("Invalid tenantId");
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
        if (!ScopeIdentifier.isExact(value)) {
            throw new IllegalArgumentException("Invalid transaction scope identifier: " + name);
        }
    }
}
