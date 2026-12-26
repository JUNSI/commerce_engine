package com.deepcommerce.apps.management.flags;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FeatureFlagOverrideRepository extends JpaRepository<FeatureFlagOverride, Long> {
    List<FeatureFlagOverride> findByTenantIdAndFlagKeyOrderByMaisonIdAscChannelAsc(String tenantId, String flagKey);
    List<FeatureFlagOverride> findByTenantIdOrderByFlagKeyAscMaisonIdAscChannelAsc(String tenantId);
    Optional<FeatureFlagOverride> findByTenantIdAndMaisonIdAndChannelAndFlagKey(
        String tenantId, String maisonId, String channel, String flagKey);
}
