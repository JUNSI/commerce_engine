package com.deepcommerce.apps.commerce.fulfillment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FulfillmentProcessRepository extends JpaRepository<FulfillmentProcess, Long> {
    Optional<FulfillmentProcess> findByTenantIdAndProcessNo(String tenantId, String processNo);

    Optional<FulfillmentProcess> findByTenantIdAndOrderNo(String tenantId, String orderNo);

    Optional<FulfillmentProcess> findByTenantIdAndOmsOrderNo(String tenantId, String omsOrderNo);

    List<FulfillmentProcess> findByTenantIdAndStatusIn(String tenantId, List<String> statuses);

    List<FulfillmentProcess> findByTenantIdAndPreorderStatusAndPreorderExpiresAtBefore(
        String tenantId, String preorderStatus, java.time.LocalDateTime cutoff);
}
