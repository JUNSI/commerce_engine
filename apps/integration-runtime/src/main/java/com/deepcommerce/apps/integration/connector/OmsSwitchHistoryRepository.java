package com.deepcommerce.apps.integration.connector;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface OmsSwitchHistoryRepository extends JpaRepository<OmsSwitchHistory, Long> {
    List<OmsSwitchHistory> findTop20ByTenantIdAndMaisonIdOrderByOperatedAtDescIdDesc(
        String tenantId, String maisonId);
}
