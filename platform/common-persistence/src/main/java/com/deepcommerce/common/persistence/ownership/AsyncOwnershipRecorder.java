package com.deepcommerce.common.persistence.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists generic ownership side records for aggregates that do not have a dedicated
 * ownership table. Records are written in the caller's transaction so the ownership fact
 * cannot diverge from the business write.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AsyncOwnershipRecorder implements OwnershipRecorder {

    private final JdbcTemplate jdbcTemplate;

    @Transactional
    @Override
    public void recordOrderOwnership(Long orderId, String orderNo, TransactionScope scope) {
        upsert("ORDER", String.valueOf(orderId), orderNo, scope, null);
    }

    @Transactional
    @Override
    public void recordCartOwnership(Long cartId, TransactionScope scope) {
        upsert("CART", String.valueOf(cartId), null, scope, null);
    }

    @Transactional
    @Override
    public void recordPaymentOwnership(Long paymentId, String paymentNo, TransactionScope scope, String paymentMerchantId) {
        upsert("PAYMENT", String.valueOf(paymentId), paymentNo, scope, paymentMerchantId);
    }

    @Transactional
    @Override
    public void recordSagaOwnership(Long sagaInstanceId, TransactionScope scope) {
        upsert("SAGA", String.valueOf(sagaInstanceId), null, scope, null);
    }

    private void upsert(String aggregateType, String aggregateId, String aggregateNo,
                        TransactionScope scope, String externalOwnerId) {
        if (scope == null || !scope.isValid()) {
            throw new IllegalArgumentException("A valid transaction scope is required to record ownership");
        }
        int updated = jdbcTemplate.update(
            "UPDATE ownership_records SET aggregate_no = ?, tenant_id = ?, maison_id = ?, market_id = ?, " +
                "selling_entity_id = ?, external_owner_id = ? WHERE aggregate_type = ? AND aggregate_id = ?",
            aggregateNo, scope.getTenantId(), scope.getMaisonId(), scope.getMarketId(),
            scope.getSellingEntityId(), externalOwnerId, aggregateType, aggregateId);
        if (updated == 0) {
            jdbcTemplate.update(
                "INSERT INTO ownership_records (aggregate_type, aggregate_id, aggregate_no, tenant_id, " +
                    "maison_id, market_id, selling_entity_id, external_owner_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                aggregateType, aggregateId, aggregateNo, scope.getTenantId(), scope.getMaisonId(),
                scope.getMarketId(), scope.getSellingEntityId(), externalOwnerId);
        }
        log.debug("[Ownership] Recorded {} {} for tenant={}", aggregateType, aggregateId, scope.getTenantId());
    }
}
