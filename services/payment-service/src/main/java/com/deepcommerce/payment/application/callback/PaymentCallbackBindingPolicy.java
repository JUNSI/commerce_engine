package com.deepcommerce.payment.application.callback;

import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Binds a verified callback to the original payment attempt by amount, currency,
 * merchant and (when present) tenant scope. Any mismatch fails closed.
 */
@Component
public class PaymentCallbackBindingPolicy {

    private final Map<String, String> expectedMerchantIds;

    public PaymentCallbackBindingPolicy(
            @Value("${ce.payment.callback.wechat.merchant-id:}") String wechatMerchantId,
            @Value("${ce.payment.callback.alipay.merchant-id:}") String alipayMerchantId,
            @Value("${ce.payment.callback.unionpay.merchant-id:}") String unionpayMerchantId,
            @Value("${ce.payment.callback.cod.merchant-id:}") String codMerchantId) {
        Map<String, String> merchants = new HashMap<>();
        putMerchant(merchants, "wechat", wechatMerchantId);
        putMerchant(merchants, "alipay", alipayMerchantId);
        putMerchant(merchants, "unionpay", unionpayMerchantId);
        putMerchant(merchants, "cod", codMerchantId);
        this.expectedMerchantIds = Collections.unmodifiableMap(merchants);
    }

    public void validate(String provider, PaymentCallbackResult result, Payment payment) {
        if (result == null || payment == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Callback binding context is incomplete");
        }
        if (result.amount() != null) {
            if (payment.getAmount() == null || payment.getAmount().compareTo(result.amount()) != 0) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Callback amount does not match payment");
            }
        }
        if (result.currency() != null && !result.currency().isBlank()) {
            if (payment.getCurrency() == null || !payment.getCurrency().equalsIgnoreCase(result.currency().trim())) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Callback currency does not match payment");
            }
        }
        if (result.merchantId() != null && !result.merchantId().isBlank()) {
            String normalized = CallbackPayloadUtils.normalizeProvider(provider);
            String expected = expectedMerchantIds.get(normalized);
            if (expected == null || expected.isBlank()) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Merchant binding is not configured for provider: " + normalized);
            }
            if (!expected.equals(result.merchantId().trim())) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Callback merchant does not match payment");
            }
        }
        if (result.tenantId() != null && !result.tenantId().isBlank()) {
            String payloadTenant = result.tenantId().trim();
            TransactionScopeContext.get().ifPresent(scope -> {
                if (scope.getTenantId() != null && !scope.getTenantId().equals(payloadTenant)) {
                    throw new DcException(DcErrorCode.FORBIDDEN,
                        "Callback tenant does not match transaction scope");
                }
            });
        }
    }

    private static void putMerchant(Map<String, String> target, String provider, String merchantId) {
        if (merchantId != null && !merchantId.isBlank()) {
            target.put(provider, merchantId.trim());
        }
    }
}
