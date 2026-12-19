package com.deepcommerce.apps.integration.connector;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface OmsConnectorAuthorizationRepository extends JpaRepository<OmsConnectorAuthorization, Long> {
    Optional<OmsConnectorAuthorization> findByTenantIdAndMaisonIdAndConnectorId(
        String tenantId, String maisonId, String connectorId);

    List<OmsConnectorAuthorization> findByTenantIdAndMaisonId(String tenantId, String maisonId);
}
