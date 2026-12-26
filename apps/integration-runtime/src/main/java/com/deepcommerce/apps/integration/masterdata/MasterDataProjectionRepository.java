package com.deepcommerce.apps.integration.masterdata;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MasterDataProjectionRepository extends JpaRepository<MasterDataProjection, Long> {
    List<MasterDataProjection> findByTenantIdAndMaisonIdOrderByDomainAscSourceIdAsc(String tenantId, String maisonId);
    List<MasterDataProjection> findByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc(String tenantId, String maisonId, String domain);
    List<MasterDataProjection> findTop20ByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc(String tenantId, String maisonId, String domain);
    boolean existsByTenantIdAndMaisonIdAndDomainAndSourceId(String tenantId, String maisonId, String domain, String sourceId);

    java.util.Optional<MasterDataProjection> findByTenantIdAndMaisonIdAndDomainAndSourceId(
        String tenantId, String maisonId, String domain, String sourceId);

    @Query(value = "SELECT p FROM MasterDataProjection p WHERE p.tenantId = :tenantId "
        + "AND p.maisonId = :maisonId AND p.domain = :domain "
        + "AND (:q IS NULL OR LOWER(p.sourceId) LIKE :q OR LOWER(p.payloadJson) LIKE :q) "
        + "AND (:channelPattern IS NULL OR LOWER(p.payloadJson) LIKE :channelPattern "
        + "OR LOWER(p.payloadJson) LIKE :channelPatternSpaced) "
        + "ORDER BY p.sourceId ASC",
        countQuery = "SELECT COUNT(p) FROM MasterDataProjection p WHERE p.tenantId = :tenantId "
            + "AND p.maisonId = :maisonId AND p.domain = :domain "
            + "AND (:q IS NULL OR LOWER(p.sourceId) LIKE :q OR LOWER(p.payloadJson) LIKE :q) "
            + "AND (:channelPattern IS NULL OR LOWER(p.payloadJson) LIKE :channelPattern "
            + "OR LOWER(p.payloadJson) LIKE :channelPatternSpaced)")
    Page<MasterDataProjection> searchDomain(@Param("tenantId") String tenantId,
                                            @Param("maisonId") String maisonId,
                                            @Param("domain") String domain,
                                            @Param("q") String q,
                                            @Param("channelPattern") String channelPattern,
                                            @Param("channelPatternSpaced") String channelPatternSpaced,
                                            Pageable pageable);
}
