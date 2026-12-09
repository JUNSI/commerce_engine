package com.deepcommerce.payment.domain.ownership;

import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RefundOwnershipRepository extends Repository<RefundOwnership, Long> {
    String SCOPED_REFUNDS = """
            select r from Refund r, RefundOwnership ownership, PaymentOwnership payment
            where r.id = ownership.refundId and ownership.originalPaymentId = payment.paymentId
              and ownership.tenantId = :tenantId
              and payment.tenantId = :tenantId
              and payment.maisonId = :maisonId
              and payment.marketId = :marketId
              and payment.sellingLegalEntityId = :sellingLegalEntityId
            """;

    RefundOwnership save(RefundOwnership ownership);

    default Optional<Refund> findOwnedRefundByNumber(String number, TransactionScope scope) {
        return findOwnedRefundByNumber(number, scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value());
    }

    @Query(SCOPED_REFUNDS + " and ownership.refundNo = :number")
    Optional<Refund> findOwnedRefundByNumber(@Param("number") String number, @Param("tenantId") String tenantId,
            @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId);

    default Page<Refund> pageOwnedRefunds(TransactionScope scope, Pageable page) {
        return pageOwnedRefunds(scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value(), page);
    }

    @Query(SCOPED_REFUNDS)
    Page<Refund> pageOwnedRefunds(@Param("tenantId") String tenantId, @Param("maisonId") String maisonId,
            @Param("marketId") String marketId, @Param("sellingLegalEntityId") String sellingLegalEntityId, Pageable page);

    @Query(SCOPED_REFUNDS + " and payment.paymentId in :paymentIds order by r.id")
    List<Refund> readOrderRefunds(@Param("paymentIds") List<Long> paymentIds, @Param("tenantId") String tenantId,
            @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId, Pageable limit);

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
