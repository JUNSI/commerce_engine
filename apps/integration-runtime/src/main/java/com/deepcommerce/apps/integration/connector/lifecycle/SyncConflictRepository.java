package com.deepcommerce.apps.integration.connector.lifecycle;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SyncConflictRepository extends JpaRepository<SyncConflict, Long> {
    List<SyncConflict> findByTenantIdAndMaisonIdOrderByCreatedAtDesc(String tenantId, String maisonId);
}
