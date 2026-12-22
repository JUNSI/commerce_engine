package com.deepcommerce.apps.integration.connector;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ConnectorHealthCheckRepository extends JpaRepository<ConnectorHealthCheck, Long> {
    Optional<ConnectorHealthCheck> findTopByConnectorIdAndInstanceIdOrderByCheckedAtDescIdDesc(
        String connectorId, String instanceId);

    List<ConnectorHealthCheck> findByConnectorIdOrderByCheckedAtDescIdDesc(String connectorId, Pageable pageable);

    List<ConnectorHealthCheck> findAllByOrderByCheckedAtDescIdDesc(Pageable pageable);

    List<ConnectorHealthCheck> findAllByOrderByCheckedAtDescIdDesc();
}
