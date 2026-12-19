package com.deepcommerce.payment.application.callback;

import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentCallbackBindingPolicyTest {

    private final PaymentCallbackBindingPolicy policy =
        new PaymentCallbackBindingPolicy("wx-merchant", "ali-merchant", "up-merchant", "cod-merchant");

    @AfterEach
    void clearScope() {
        TransactionScopeContext.clear();
    }

    @Test
    void shouldAcceptMatchingAmountCurrencyAndMerchant() {
        Payment payment = payment("100.00", "CNY");
        PaymentCallbackResult result = result("wechat", "wx-merchant", new BigDecimal("100.00"), "CNY", null);

        assertThatCode(() -> policy.validate("wechat-pay", result, payment)).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectAmountMismatch() {
        Payment payment = payment("100.00", "CNY");
        PaymentCallbackResult result = result("alipay", null, new BigDecimal("99.99"), "CNY", null);

        assertThatThrownBy(() -> policy.validate("alipay", result, payment))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("amount does not match");
    }

    @Test
    void shouldRejectCurrencyMismatch() {
        Payment payment = payment("100.00", "CNY");
        PaymentCallbackResult result = result("alipay", null, new BigDecimal("100.00"), "USD", null);

        assertThatThrownBy(() -> policy.validate("alipay", result, payment))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("currency does not match");
    }

    @Test
    void shouldRejectMerchantMismatchAndUnconfiguredMerchant() {
        Payment payment = payment("100.00", "CNY");
        PaymentCallbackResult wrong = result("alipay", "other-merchant", new BigDecimal("100.00"), "CNY", null);
        PaymentCallbackResult unconfigured = result("wechat", "wx-merchant", new BigDecimal("100.00"), "CNY", null);
        PaymentCallbackBindingPolicy empty = new PaymentCallbackBindingPolicy("", "", "", "");

        assertThatThrownBy(() -> policy.validate("alipay", wrong, payment))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("merchant does not match");
        assertThatThrownBy(() -> empty.validate("wechat-pay", unconfigured, payment))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("Merchant binding is not configured");
    }

    @Test
    void shouldRejectTenantMismatchAgainstTransactionScope() {
        Payment payment = payment("100.00", "CNY");
        PaymentCallbackResult result = result("alipay", null, new BigDecimal("100.00"), "CNY", "tenant-b");
        TransactionScopeContext.set(TransactionScope.builder().tenantId("tenant-a").build());

        assertThatThrownBy(() -> policy.validate("alipay", result, payment))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("tenant does not match");
    }

    private Payment payment(String amount, String currency) {
        Payment payment = new Payment();
        payment.setPaymentNo("PMT001");
        payment.setAmount(new BigDecimal(amount));
        payment.setCurrency(currency);
        payment.setStatus("PAYING");
        return payment;
    }

    private PaymentCallbackResult result(String provider, String merchantId, BigDecimal amount,
                                         String currency, String tenantId) {
        return new PaymentCallbackResult(provider, "PMT001", "SUCCESS", "TX-1", merchantId,
            amount, currency, tenantId, "event-key", "payload-hash");
    }
}
