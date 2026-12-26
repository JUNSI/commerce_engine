package com.deepcommerce.apps.integration.connector;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface OmsSwitchHistoryRepository extends JpaRepository<OmsSwitchHistory, Long>,
        JpaSpecificationExecutor<OmsSwitchHistory> {
    List<OmsSwitchHistory> findTop20ByTenantIdAndMaisonIdOrderByOperatedAtDescIdDesc(
        String tenantId, String maisonId);
}
