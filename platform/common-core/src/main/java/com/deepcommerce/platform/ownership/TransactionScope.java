package com.deepcommerce.platform.ownership;

import lombok.Builder;
import lombok.Value;

/**
 * Defines the transactional ownership scope for a business operation.
 * Used to tag entities with their originating tenant, maison, market, and selling entity.
 */
@Value
@Builder
public class TransactionScope {
    String tenantId;
    String maisonId;
    String marketId;
    String sellingEntityId;

    public boolean isValid() {
        return ScopeIdentifier.isTenant(tenantId) && ScopeIdentifier.isExact(maisonId)
                && ScopeIdentifier.isExact(marketId) && ScopeIdentifier.isExact(sellingEntityId);
    }
}
