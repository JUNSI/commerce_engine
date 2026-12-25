package com.deepcommerce.apps.integration.connector.lifecycle;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CustomerProjectionRepository extends JpaRepository<CustomerProjection, Long> {
    Optional<CustomerProjection> findByTenantIdAndMaisonIdAndCustomerId(String tenantId, String maisonId, String customerId);
}
