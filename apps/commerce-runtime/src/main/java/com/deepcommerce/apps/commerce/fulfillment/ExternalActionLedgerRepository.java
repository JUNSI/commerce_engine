package com.deepcommerce.apps.commerce.fulfillment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ExternalActionLedgerRepository extends JpaRepository<ExternalActionLedger, Long> {
    Optional<ExternalActionLedger> findByTenantIdAndActionTypeAndIdempotencyKey(
        String tenantId, String actionType, String idempotencyKey);

    List<ExternalActionLedger> findByTenantIdAndOrderNoOrderByCreatedAtAsc(String tenantId, String orderNo);

    List<ExternalActionLedger> findByTenantIdAndProcessNoOrderByCreatedAtAsc(String tenantId, String processNo);
}
