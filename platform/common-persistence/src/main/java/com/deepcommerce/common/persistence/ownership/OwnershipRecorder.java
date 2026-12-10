package com.deepcommerce.common.persistence.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;

/**
 * Records ownership for a business entity asynchronously.
 * Phase 1 (v2.0): fire-and-forget recording, does not block main transaction.
 * Phase 2 (future): enforce ownership check before write.
 */
public interface OwnershipRecorder {
    void recordOrderOwnership(Long orderId, String orderNo, TransactionScope scope);
    void recordCartOwnership(Long cartId, TransactionScope scope);
    void recordPaymentOwnership(Long paymentId, String paymentNo, TransactionScope scope, String paymentMerchantId);
    void recordSagaOwnership(Long sagaInstanceId, TransactionScope scope);
}
