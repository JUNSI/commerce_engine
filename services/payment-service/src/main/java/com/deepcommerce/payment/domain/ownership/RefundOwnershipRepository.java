package com.deepcommerce.payment.domain.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface RefundOwnershipRepository extends Repository<RefundOwnership, Long> {
    RefundOwnership save(RefundOwnership ownership);

    default Optional<PaymentMerchantId> findOriginalMerchant(long refundId, TransactionScope scope) {
        return findOriginalPayment(refundId, scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value()).map(PaymentOwnership::merchant);
    }

    @Query("""
            select payment from RefundOwnership refund, PaymentOwnership payment
            where refund.refundId = :refundId and refund.originalPaymentId = payment.paymentId
              and payment.tenantId = :tenantId
              and payment.maisonId = :maisonId
              and payment.marketId = :marketId
              and payment.sellingLegalEntityId = :sellingLegalEntityId
            """)
    Optional<PaymentOwnership> findOriginalPayment(@Param("refundId") long refundId, @Param("tenantId") String tenantId,
            @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId);
}
