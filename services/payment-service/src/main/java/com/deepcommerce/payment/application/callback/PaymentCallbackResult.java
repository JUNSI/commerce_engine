package com.deepcommerce.payment.application.callback;

import java.math.BigDecimal;

/**
 * Verified and parsed PSP callback payload. Channels only produce this after signature
 * verification; state transitions and idempotency are owned by the payment service.
 */
public record PaymentCallbackResult(
    String provider,
    String paymentNo,
    String targetStatus,
    String thirdPartyTxId,
    String merchantId,
    BigDecimal amount,
    String currency,
    String tenantId,
    String eventKey,
    String payloadHash
) {
}
