package com.deepcommerce.common.persistence.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Async implementation of OwnershipRecorder using Spring @Async.
 * Phase 1: logs and records to outbox table for eventual consistency.
 */
@Slf4j
@Component
public class AsyncOwnershipRecorder implements OwnershipRecorder {

    @Async
    @Override
    public void recordOrderOwnership(Long orderId, String orderNo, TransactionScope scope) {
        log.info("[Ownership] Recording order ownership: orderId={}, orderNo={}, tenantId={}",
                orderId, orderNo, scope.getTenantId());
        // TODO: write to outbox / ownership table
    }

    @Async
    @Override
    public void recordCartOwnership(Long cartId, TransactionScope scope) {
        log.info("[Ownership] Recording cart ownership: cartId={}, tenantId={}",
                cartId, scope.getTenantId());
    }

    @Async
    @Override
    public void recordPaymentOwnership(Long paymentId, String paymentNo, TransactionScope scope, String paymentMerchantId) {
        log.info("[Ownership] Recording payment ownership: paymentId={}, paymentNo={}, tenantId={}",
                paymentId, paymentNo, scope.getTenantId());
    }

    @Async
    @Override
    public void recordSagaOwnership(Long sagaInstanceId, TransactionScope scope) {
        log.info("[Ownership] Recording saga ownership: sagaInstanceId={}, tenantId={}",
                sagaInstanceId, scope.getTenantId());
    }
}
