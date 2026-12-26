package com.deepcommerce.adminbff.domain.reconciliation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ReconciliationWorkItemRepository extends JpaRepository<ReconciliationWorkItem, Long> {
    Optional<ReconciliationWorkItem> findByWorkItemNo(String workItemNo);
    Optional<ReconciliationWorkItem> findFirstByTenantIdAndDomainAndExternalRefAndDiscrepancyTypeAndStatusIn(
        String tenantId, String domain, String externalRef, String discrepancyType, List<String> statuses);
    List<ReconciliationWorkItem> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    List<ReconciliationWorkItem> findByTenantIdAndStatusOrderByCreatedAtDesc(String tenantId, String status);
    List<ReconciliationWorkItem> findByTenantIdAndDomainOrderByCreatedAtDesc(String tenantId, String domain);
}
