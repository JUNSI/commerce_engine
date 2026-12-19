package com.deepcommerce.apps.integration.connector;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface InventorySellableProjectionRepository extends JpaRepository<InventorySellableProjection, Long> {
    Optional<InventorySellableProjection> findByTenantIdAndMaisonIdAndMarketIdAndSellingEntityIdAndNodeCodeAndChannelAndSku(
        String tenantId, String maisonId, String marketId, String sellingEntityId,
        String nodeCode, String channel, String sku);
}
