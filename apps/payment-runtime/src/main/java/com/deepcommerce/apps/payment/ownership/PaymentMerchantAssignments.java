package com.deepcommerce.apps.payment.ownership;

import com.deepcommerce.payment.domain.ownership.PaymentMerchantId;
import com.deepcommerce.platform.ownership.TransactionScope;

/** Provides the approved merchant assignments for new payments. */
@FunctionalInterface
public interface PaymentMerchantAssignments {
    boolean contains(TransactionScope scope, PaymentMerchantId merchantId);
}
