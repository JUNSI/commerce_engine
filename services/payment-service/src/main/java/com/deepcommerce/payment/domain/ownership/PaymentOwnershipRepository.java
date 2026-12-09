package com.deepcommerce.payment.domain.ownership;

import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PaymentOwnershipRepository extends Repository<PaymentOwnership, Long> {
    String SCOPED_PAYMENTS = """
            select p from Payment p, PaymentOwnership ownership
            where p.id = ownership.paymentId
              and ownership.tenantId = :tenantId
              and ownership.maisonId = :maisonId
              and ownership.marketId = :marketId
              and ownership.sellingLegalEntityId = :sellingLegalEntityId
            """;

    PaymentOwnership save(PaymentOwnership ownership);

    default Optional<Payment> findOwnedPaymentByNumber(String number, TransactionScope scope) {
        return findOwnedPaymentByNumber(number, scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value());
    }

    @Query(SCOPED_PAYMENTS + " and ownership.paymentNo = :number")
    Optional<Payment> findOwnedPaymentByNumber(@Param("number") String number, @Param("tenantId") String tenantId,
            @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId);

    default Page<Payment> pageOwnedPayments(TransactionScope scope, Pageable page) {
        return pageOwnedPayments(scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value(), page);
    }

    @Query(SCOPED_PAYMENTS)
    Page<Payment> pageOwnedPayments(@Param("tenantId") String tenantId, @Param("maisonId") String maisonId,
            @Param("marketId") String marketId, @Param("sellingLegalEntityId") String sellingLegalEntityId, Pageable page);

    @Query(value = """
            SELECT p.* FROM payments p JOIN payment_ownership owned ON p.id = owned.payment_id
            WHERE owned.tenant_id = :tenantId AND owned.maison_id = :maisonId
              AND owned.market_id = :marketId AND owned.selling_legal_entity_id = :sellingLegalEntityId
              AND p.order_id = :orderId AND p.order_no = :orderNumber
              AND p.order_no COLLATE utf8mb4_0900_bin = :orderNumber
            ORDER BY p.id LIMIT :limit
            """, nativeQuery = true)
    List<Payment> readOrderPayments(@Param("orderId") long orderId, @Param("orderNumber") String orderNumber,
            @Param("tenantId") String tenantId, @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId, @Param("limit") int limit);

    default Optional<PaymentOwnership> findOwnedPayment(long paymentId, TransactionScope scope) {
        return findByPaymentIdAndTenantIdAndMaisonIdAndMarketIdAndSellingLegalEntityId(paymentId,
                scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value());
    }

    Optional<PaymentOwnership> findByPaymentIdAndTenantIdAndMaisonIdAndMarketIdAndSellingLegalEntityId(
            long paymentId, String tenantId, String maisonId, String marketId, String sellingLegalEntityId);
}
