package com.deepcommerce.apps.integration.connector;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ConnectorOperationEventRepository extends JpaRepository<ConnectorOperationEvent, Long> {
    List<ConnectorOperationEvent> findTop100ByTenantIdAndMaisonIdOrderByOperatedAtDescIdDesc(
        String tenantId, String maisonId);

    List<ConnectorOperationEvent> findTop200ByTenantIdAndMaisonIdOrderByOperatedAtDescIdDesc(
        String tenantId, String maisonId, Pageable pageable);

    List<ConnectorOperationEvent> findByTenantIdAndMaisonIdAndConnectorIdOrderByOperatedAtDescIdDesc(
        String tenantId, String maisonId, String connectorId);
}
