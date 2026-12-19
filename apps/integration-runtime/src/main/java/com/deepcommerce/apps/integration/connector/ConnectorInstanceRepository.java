package com.deepcommerce.apps.integration.connector;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ConnectorInstanceRepository extends JpaRepository<ConnectorInstance, String> {
    List<ConnectorInstance> findByConnectorIdOrderByEnvironmentAsc(String connectorId);
    Optional<ConnectorInstance> findFirstByConnectorIdOrderByEnvironmentAsc(String connectorId);
}
