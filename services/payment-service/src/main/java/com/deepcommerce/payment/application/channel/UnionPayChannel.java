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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class UnionPayChannel implements PaymentChannel {
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;
    private final PaymentCallbackVerifier callbackVerifier;

    @Value("${mock.unionpay.url:http://mock-pay-unionpay:8080}")
    private String mockUrl;

    @Value("${ce.payment.mock.enabled:false}")
    private boolean mockEnabled;

    @Override
    public String getName() { return "unionpay"; }

    @Override
    public Map<String, Object> initiate(Payment payment) {
        requireMockEnabled("initiate");
        log.info("[UnionPay] Initiate payment {} via mock", payment.getPaymentNo());
        try {
            String url = mockUrl + "/gateway/api/appTransReq.do";
            int txnAmt = payment.getAmount().multiply(new BigDecimal("100")).intValue();
            Map<String, Object> body = Map.of(
                "orderId", payment.getPaymentNo(),
                "txnAmt", String.valueOf(txnAmt),
                "currencyCode", "156"
            );
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            ResponseEntity<Map> response = restTemplate.postForEntity(url, new HttpEntity<>(body, headers), Map.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                log.info("[UnionPay] Mock initiate success for {}", payment.getPaymentNo());
                return Map.of(
                    "tradeNo", payment.getPaymentNo(),
                    "qrCode", "https://qr.unionpay.com/mock_" + payment.getPaymentNo(),
                    "form", "<form>mock</form>",
                    "source", "mock"
                );
            }
        } catch (Exception e) {
            log.warn("[UnionPay] Mock initiate failed for {}, falling back to stub: {}", payment.getPaymentNo(), e.getMessage());
        }
        return Map.of(
            "tradeNo", payment.getPaymentNo(),
            "qrCode", "https://qr.unionpay.com/stub_" + payment.getPaymentNo(),
            "form", "<form>stub</form>",
            "source", "stub"
        );
    }

    @Override
    public PaymentCallbackResult verifyAndParseCallback(String payload, Map<String, String> headers) {
        PaymentCallbackVerifier.VerifiedCallback verified = callbackVerifier.verify(getName(), payload, headers);
        JsonNode node = CallbackPayloadUtils.parseObject(objectMapper, getName(), verified.payload());
        String paymentNo = CallbackPayloadUtils.text(
            node, "orderId", "order_id", "out_trade_no", "paymentNo", "payment_no");
        if (paymentNo == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Missing payment reference in unionpay callback payload");
        }
        String respCode = CallbackPayloadUtils.text(node, "respCode", "resp_code");
        String targetStatus = null;
        if (respCode != null) {
            targetStatus = switch (respCode.trim().toUpperCase(Locale.ROOT)) {
                case "00" -> PaymentStatus.SUCCESS.name();
                case "03", "04", "05" -> null;
                default -> PaymentStatus.CLOSED.name();
            };
        }
        String queryId = CallbackPayloadUtils.text(node, "queryId", "query_id", "transactionId", "transaction_id");
        BigDecimal amount = null;
        if (node.hasNonNull("txnAmt") || node.hasNonNull("txn_amt")) {
            amount = CallbackPayloadUtils.centsToAmount(
                CallbackPayloadUtils.decimal(node, "txnAmt", "txn_amt"));
        }
        if (amount == null) {
            amount = CallbackPayloadUtils.decimal(node, "amount", "total_amount");
        }
        String currency = CallbackPayloadUtils.normalizeCurrency(
            CallbackPayloadUtils.text(node, "currencyCode", "currency_code", "currency"));
        String merchantId = CallbackPayloadUtils.text(
            node, "merchantId", "merchant_id", "merchantNo", "merchant_no", "mchid");
        String tenantId = CallbackPayloadUtils.text(node, "tenantId", "tenant_id");
        String eventKey = CallbackPayloadUtils.eventKey(
            verified.provider(), paymentNo, targetStatus, queryId, verified.payloadHash());
        return new PaymentCallbackResult(verified.provider(), paymentNo, targetStatus, queryId,
            merchantId, amount, currency, tenantId, eventKey, verified.payloadHash());
    }

    @Override
    public Refund refund(Payment payment, BigDecimal amount, String reason) {
        requireMockEnabled("refund");
        log.info("[UnionPay] Refund {} for payment {} via mock", amount, payment.getPaymentNo());
        try {
            String url = mockUrl + "/gateway/api/refund.do";
            int txnAmt = amount.multiply(new BigDecimal("100")).intValue();
            Map<String, Object> body = Map.of(
                "orderId", payment.getPaymentNo(),
                "origQryId", payment.getThirdPartyTxId() != null ? payment.getThirdPartyTxId() : payment.getPaymentNo(),
                "txnAmt", String.valueOf(txnAmt),
                "currencyCode", "156"
            );
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            ResponseEntity<Map> response = restTemplate.postForEntity(url, new HttpEntity<>(body, headers), Map.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                log.info("[UnionPay] Mock refund success for {}", payment.getPaymentNo());
                Refund refund = new Refund();
                refund.setPaymentId(payment.getId());
                refund.setRefundNo("REF" + System.currentTimeMillis());
                refund.setAmount(amount);
                refund.setCurrency(payment.getCurrency());
                refund.setStatus("SUCCESS");
                refund.setReason(reason);
                refund.setChannel(payment.getChannel());
                refund.setThirdPartyRefundId(payment.getThirdPartyTxId());
                return refund;
            }
        } catch (Exception e) {
            log.warn("[UnionPay] Mock refund failed for {}, falling back to null: {}", payment.getPaymentNo(), e.getMessage());
        }
        return null;
    }

    @Override
    public Map<String, Object> queryInstallmentPlans(Payment payment) {
        return Map.of(
            "supported", true,
            "plans", java.util.List.of(
                Map.of("periods", 3, "feeRate", "0.015", "perPeriod", payment.getAmount().multiply(new BigDecimal("0.34")).setScale(2, java.math.RoundingMode.HALF_UP)),
                Map.of("periods", 6, "feeRate", "0.030", "perPeriod", payment.getAmount().multiply(new BigDecimal("0.17")).setScale(2, java.math.RoundingMode.HALF_UP)),
                Map.of("periods", 12, "feeRate", "0.055", "perPeriod", payment.getAmount().multiply(new BigDecimal("0.09")).setScale(2, java.math.RoundingMode.HALF_UP))
            )
        );
    }

    @Override
    public String generatePblLink(Payment payment) {
        return "https://pay.example.com/pbl/unionpay/" + payment.getPaymentNo();
    }

    private void requireMockEnabled(String operation) {
        if (!mockEnabled) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED,
                "UnionPay live PSP adapter is not configured; " + operation + " is disabled while mock mode is off");
        }
    }
}
