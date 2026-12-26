package com.deepcommerce.apps.management.flags;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FeatureFlagHistoryRepository extends JpaRepository<FeatureFlagHistory, Long> {
    List<FeatureFlagHistory> findByTenantIdAndFlagKeyOrderByCreatedAtDescIdDesc(String tenantId, String flagKey);
    List<FeatureFlagHistory> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    Optional<FeatureFlagHistory> findFirstByTenantIdAndFlagKeyAndVersionNoOrderByIdDesc(
        String tenantId, String flagKey, Integer versionNo);
}
