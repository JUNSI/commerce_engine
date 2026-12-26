package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.PolicyRelease;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PolicyReleaseRepository extends JpaRepository<PolicyRelease, Long> {
    Optional<PolicyRelease> findByReleaseNo(String releaseNo);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PolicyRelease p WHERE p.releaseNo = :releaseNo")
    Optional<PolicyRelease> findByReleaseNoForUpdate(@Param("releaseNo") String releaseNo);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PolicyRelease p WHERE p.tenantId = :tenantId AND p.maisonId = :maisonId")
    List<PolicyRelease> findByScopeForUpdate(@Param("tenantId") String tenantId, @Param("maisonId") String maisonId);

    boolean existsByReleaseNo(String releaseNo);

    List<PolicyRelease> findByTenantIdAndMaisonIdOrderByCreatedAtDesc(String tenantId, String maisonId);

    List<PolicyRelease> findByTenantIdAndMaisonId(String tenantId, String maisonId);

    List<PolicyRelease> findByTenantIdAndMaisonIdAndStatus(String tenantId, String maisonId, String status);

    List<PolicyRelease> findByTenantIdAndMaisonIdAndStatusOrderByActivatedAtDesc(String tenantId, String maisonId, String status);

    List<PolicyRelease> findByTenantIdAndMaisonIdAndMarketIdAndSellingEntityIdAndStatus(
            String tenantId, String maisonId, String marketId, String sellingEntityId, String status);
}
