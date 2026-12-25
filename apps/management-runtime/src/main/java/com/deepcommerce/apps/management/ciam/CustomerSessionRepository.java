package com.deepcommerce.apps.management.ciam;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CustomerSessionRepository extends JpaRepository<CustomerSession, Long> {
    Optional<CustomerSession> findBySessionId(String sessionId);
    List<CustomerSession> findByTenantIdAndCustomerIdOrderByIssuedAtDesc(String tenantId, String customerId);
}
