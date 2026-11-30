package com.deepcommerce.payment.domain.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.repository.Repository;

import java.util.Optional;

public interface PaymentOwnershipRepository extends Repository<PaymentOwnership, Long> {
    PaymentOwnership save(PaymentOwnership ownership);

    default Optional<PaymentOwnership> findOwnedPayment(long paymentId, TransactionScope scope) {
        return findByPaymentIdAndTenantIdAndMaisonIdAndMarketIdAndSellingLegalEntityId(paymentId,
                scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value());
    }

    Optional<PaymentOwnership> findByPaymentIdAndTenantIdAndMaisonIdAndMarketIdAndSellingLegalEntityId(
            long paymentId, String tenantId, String maisonId, String marketId, String sellingLegalEntityId);
}
