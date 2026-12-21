package com.deepcommerce.payment.domain.repository;

import com.deepcommerce.payment.domain.entity.PaymentRefund;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentRefundRepository extends JpaRepository<PaymentRefund, Long> {
    Optional<PaymentRefund> findByTenantIdAndRefundNo(String tenantId, String refundNo);
    Optional<PaymentRefund> findByTenantIdAndIdempotencyKey(String tenantId, String idempotencyKey);
    Optional<PaymentRefund> findFirstByTenantIdAndRmaNoOrderByCreatedAtDesc(String tenantId, String rmaNo);
    List<PaymentRefund> findByTenantIdAndIntentNoOrderByCreatedAtDesc(String tenantId, String intentNo);
    List<PaymentRefund> findByTenantIdAndOrderNoOrderByCreatedAtDesc(String tenantId, String orderNo);

    @Query("select coalesce(sum(r.amount), 0) from PaymentRefund r "
        + "where r.tenantId = :tenantId and r.intentNo = :intentNo and r.status = 'SUCCEEDED'")
    BigDecimal sumSucceededAmountByIntent(@Param("tenantId") String tenantId, @Param("intentNo") String intentNo);
}
