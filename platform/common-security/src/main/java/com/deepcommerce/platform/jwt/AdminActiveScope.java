package com.deepcommerce.platform.jwt;

import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;

import java.util.Map;
import java.util.Optional;

/** Canonical scope object for a verified Admin session, independent of role claims. */
public final class AdminActiveScope {
    public static final String VERIFIED_FIELD = "active_transaction_scope";

    private AdminActiveScope() {}

    public static Optional<TransactionScope> decode(Object claim) {
        if (!(claim instanceof Map<?, ?> values) || values.size() != 4
                || !(values.get("tenant") instanceof String tenant)
                || !(values.get("maison") instanceof String maison)
                || !(values.get("market") instanceof String market)
                || !(values.get("seller") instanceof String seller)) {
            return Optional.empty();
        }
        try {
            return Optional.of(new TransactionScope(new TenantId(tenant), new MaisonId(maison), new MarketId(market),
                    new SellingLegalEntityId(seller)));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    public static Map<String, String> encode(TransactionScope scope) {
        return Map.of("tenant", scope.tenantId().value(), "maison", scope.maisonId().value(),
                "market", scope.marketId().value(), "seller", scope.sellingLegalEntityId().value());
    }
}
