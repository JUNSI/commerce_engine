package com.deepcommerce.payment.application.channel;

import com.deepcommerce.payment.application.callback.CallbackPayloadUtils;
import com.deepcommerce.payment.application.callback.PaymentCallbackResult;
import com.deepcommerce.payment.application.callback.PaymentCallbackVerifier;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentStatus;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class CodChannel implements PaymentChannel {
    private final ObjectMapper objectMapper;
    private final PaymentCallbackVerifier callbackVerifier;

    @Override
    public String getName() { return "cod"; }

    @Override
    public Map<String, Object> initiate(Payment payment) {
        log.info("[COD] Initiate payment {} (no remote call needed)", payment.getPaymentNo());
        return Map.of(
            "tradeNo", payment.getPaymentNo(),
            "message", "Cash on delivery - no prepayment required"
        );
    }

    @Override
    public PaymentCallbackResult verifyAndParseCallback(String payload, Map<String, String> headers) {
        PaymentCallbackVerifier.VerifiedCallback verified = callbackVerifier.verify(getName(), payload, headers);
        JsonNode node = CallbackPayloadUtils.parseObject(objectMapper, getName(), verified.payload());
        String paymentNo = CallbackPayloadUtils.text(node, "paymentNo", "payment_no", "out_trade_no");
        if (paymentNo == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Missing payment reference in cod callback payload");
        }
        String status = CallbackPayloadUtils.text(node, "status", "event", "eventType");
        String targetStatus = switch (status == null ? "" : status.toUpperCase(Locale.ROOT)) {
            case "DELIVERED", "PAID", "SUCCESS", "POD_CONFIRMED" -> PaymentStatus.SUCCESS.name();
            case "CANCELLED", "CANCELED", "RETURNED", "CLOSED" -> PaymentStatus.CLOSED.name();
            default -> null;
        };
        String transactionId = CallbackPayloadUtils.text(
            node, "transactionId", "transaction_id", "deliveryNo", "delivery_no");
        BigDecimal amount = CallbackPayloadUtils.decimal(node, "amount", "total_amount");
        String currency = CallbackPayloadUtils.normalizeCurrency(
            CallbackPayloadUtils.text(node, "currency", "currency_code", "currencyCode"));
        String merchantId = CallbackPayloadUtils.text(node, "merchantId", "merchant_id");
        String tenantId = CallbackPayloadUtils.text(node, "tenantId", "tenant_id");
        String eventKey = CallbackPayloadUtils.eventKey(
            verified.provider(), paymentNo, targetStatus, transactionId, verified.payloadHash());
        return new PaymentCallbackResult(verified.provider(), paymentNo, targetStatus, transactionId,
            merchantId, amount, currency, tenantId, eventKey, verified.payloadHash());
    }

    @Override
    public Refund refund(Payment payment, BigDecimal amount, String reason) {
        log.info("[COD] Refund {} for payment {} (manual process)", amount, payment.getPaymentNo());
        // COD refunds are typically handled manually or through cash return
        Refund refund = new Refund();
        refund.setPaymentId(payment.getId());
        refund.setRefundNo(java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase());
        refund.setAmount(amount);
        refund.setCurrency(payment.getCurrency());
        refund.setStatus("SUCCESS");
        refund.setReason(reason);
        refund.setRefundedAt(LocalDateTime.now());
        refund.setChannel("cod");
        return refund;
    }

    @Override
    public Map<String, Object> queryInstallmentPlans(Payment payment) {
        return Map.of("supported", false, "message", "COD does not support installments");
    }

    @Override
    public String generatePblLink(Payment payment) {
        // COD does not support pay-by-link
        return "https://pay.example.com/pbl/cod/unsupported";
    }
}
