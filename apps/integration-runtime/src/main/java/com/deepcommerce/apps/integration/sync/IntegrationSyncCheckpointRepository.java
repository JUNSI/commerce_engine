package com.deepcommerce.apps.integration.sync;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface IntegrationSyncCheckpointRepository extends JpaRepository<IntegrationSyncCheckpoint, Long> {
    Optional<IntegrationSyncCheckpoint> findByTenantIdAndMaisonIdAndSyncKey(
        String tenantId, String maisonId, String syncKey);

    List<IntegrationSyncCheckpoint> findByTenantIdAndMaisonIdOrderBySyncKeyAsc(String tenantId, String maisonId);
}
