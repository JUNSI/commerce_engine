package com.deepcommerce.payment.application.channel;

import com.deepcommerce.payment.application.callback.PaymentCallbackResult;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.Refund;

import java.math.BigDecimal;
import java.util.Map;

public interface PaymentChannel {
    String getName();

    Map<String, Object> initiate(Payment payment);

    /**
     * Verifies the provider signature/timestamp/nonce and parses the callback without mutating
     * payment state. Invalid or unverified payloads must throw and never mutate state.
     */
    PaymentCallbackResult verifyAndParseCallback(String payload, Map<String, String> headers);

    Refund refund(Payment payment, BigDecimal amount, String reason);

    Map<String, Object> queryInstallmentPlans(Payment payment);

    String generatePblLink(Payment payment);
}
