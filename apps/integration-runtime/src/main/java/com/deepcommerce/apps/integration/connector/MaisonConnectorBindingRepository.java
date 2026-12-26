package com.deepcommerce.apps.integration.connector;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface MaisonConnectorBindingRepository extends JpaRepository<MaisonConnectorBinding, Long> {
    List<MaisonConnectorBinding> findByTenantIdAndMaisonId(String tenantId, String maisonId);
    Optional<MaisonConnectorBinding> findByTenantIdAndMaisonIdAndConnectorType(String tenantId, String maisonId, String connectorType);
    List<MaisonConnectorBinding> findByConnectorTypeAndConnectorId(String connectorType, String connectorId);
}
