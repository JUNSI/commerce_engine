package com.deepcommerce.apps.integration.connector.mirror;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MarketplaceMirrorRecordRepository extends JpaRepository<MarketplaceMirrorRecord, Long> {
    Optional<MarketplaceMirrorRecord> findByTenantIdAndMaisonIdAndRecordTypeAndExternalId(
        String tenantId, String maisonId, String recordType, String externalId);
    List<MarketplaceMirrorRecord> findByTenantIdAndMaisonIdOrderByUpdatedAtDesc(String tenantId, String maisonId);
    List<MarketplaceMirrorRecord> findByTenantIdAndMaisonIdAndRecordTypeOrderByUpdatedAtDesc(
        String tenantId, String maisonId, String recordType);
}
