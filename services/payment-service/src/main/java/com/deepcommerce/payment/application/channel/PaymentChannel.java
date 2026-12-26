package com.deepcommerce.payment.application.channel;

import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.Refund;

import java.math.BigDecimal;
import java.util.Map;

public interface PaymentChannel {
    String getName();

    Map<String, Object> initiate(Payment payment);

    Payment callback(String payload, Map<String, String> headers);

    Refund refund(Payment payment, BigDecimal amount, String reason, String refundNo);

    Map<String, Object> queryInstallmentPlans(Payment payment);

    String generatePblLink(Payment payment);
}
