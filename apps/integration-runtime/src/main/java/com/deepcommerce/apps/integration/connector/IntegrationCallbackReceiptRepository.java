package com.deepcommerce.apps.integration.connector;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface IntegrationCallbackReceiptRepository extends JpaRepository<IntegrationCallbackReceipt, Long> {
    Optional<IntegrationCallbackReceipt> findByTenantIdAndProviderAndEventId(
        String tenantId, String provider, String eventId);

    Page<IntegrationCallbackReceipt> findByTenantIdOrderByReceivedAtDesc(String tenantId, Pageable pageable);

    Page<IntegrationCallbackReceipt> findByTenantIdAndStatusOrderByReceivedAtDesc(
        String tenantId, String status, Pageable pageable);
}
