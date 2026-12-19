package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.PolicyRelease;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PolicyReleaseRepository extends JpaRepository<PolicyRelease, Long> {
    Optional<PolicyRelease> findByReleaseNo(String releaseNo);

    boolean existsByReleaseNo(String releaseNo);

    List<PolicyRelease> findByTenantIdAndMaisonIdOrderByCreatedAtDesc(String tenantId, String maisonId);

    List<PolicyRelease> findByTenantIdAndMaisonId(String tenantId, String maisonId);

    List<PolicyRelease> findByTenantIdAndMaisonIdAndStatus(String tenantId, String maisonId, String status);

    List<PolicyRelease> findByTenantIdAndMaisonIdAndStatusOrderByActivatedAtDesc(String tenantId, String maisonId, String status);

    List<PolicyRelease> findByTenantIdAndMaisonIdAndMarketIdAndSellingEntityIdAndStatus(
            String tenantId, String maisonId, String marketId, String sellingEntityId, String status);
}
