package com.deepcommerce.apps.integration.masterdata;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MasterDataProjectionRepository extends JpaRepository<MasterDataProjection, Long> {
    List<MasterDataProjection> findByTenantIdAndMaisonIdOrderByDomainAscSourceIdAsc(String tenantId, String maisonId);
    List<MasterDataProjection> findByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc(String tenantId, String maisonId, String domain);
    boolean existsByTenantIdAndMaisonIdAndDomainAndSourceId(String tenantId, String maisonId, String domain, String sourceId);
}
