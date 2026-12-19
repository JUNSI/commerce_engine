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
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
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
public class WechatPayChannel implements PaymentChannel {
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;
    private final PaymentCallbackVerifier callbackVerifier;

    @Value("${mock.wechat.url:http://mock-pay-wechat:8080}")
    private String mockUrl;

    @Value("${ce.payment.mock.enabled:false}")
    private boolean mockEnabled;

    @Override
    public String getName() { return "wechat-pay"; }

    @Override
    @CircuitBreaker(name = "paymentChannel", fallbackMethod = "initiateFallback")
    @Retry(name = "paymentChannel")
    public Map<String, Object> initiate(Payment payment) {
        requireMockEnabled("initiate");
        log.info("[WechatPay] Initiate payment {} via mock", payment.getPaymentNo());
        String url = mockUrl + "/v3/pay/transactions/native";
        int amountTotal = payment.getAmount().multiply(new BigDecimal("100")).intValue();
        Map<String, Object> body = Map.of(
            "out_trade_no", payment.getPaymentNo(),
            "description", "DEEP Commerce Payment",
            "amount", Map.of("total", amountTotal, "currency", "CNY"),
            "notify_url", "http://payment-service:8082/api/v1/payments/wechat-pay/callback"
        );
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Map> response = restTemplate.postForEntity(url, new HttpEntity<>(body, headers), Map.class);
        if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
            Map<String, Object> respBody = response.getBody();
            String codeUrl = (String) respBody.get("code_url");
            log.info("[WechatPay] Mock initiate success for {}, code_url={}", payment.getPaymentNo(), codeUrl);
            return Map.of(
                "appId", "wx_app_id",
                "prepayId", "wx_prepay_" + payment.getPaymentNo(),
                "nonceStr", java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16),
                "timeStamp", String.valueOf(System.currentTimeMillis() / 1000),
                "package", "prepay_id=" + payment.getPaymentNo(),
                "signType", "RSA",
                "paySign", "stub_sign",
                "codeUrl", codeUrl != null ? codeUrl : "weixin://wxpay/bizpayurl?pr=" + payment.getPaymentNo(),
                "source", "mock"
            );
        }
        throw new DcException(DcErrorCode.PAYMENT_FAILED,
            "WechatPay mock initiate returned non-2xx status: " + response.getStatusCode());
    }

    private Map<String, Object> initiateFallback(Payment payment, Exception ex) {
        if (!mockEnabled) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED,
                "WeChat Pay live PSP adapter is not configured; mock mode is disabled");
        }
        log.warn("[WechatPay] Circuit breaker open for {}, falling back to stub: {}", payment.getPaymentNo(), ex.getMessage());
        return Map.of(
            "appId", "wx_app_id",
            "prepayId", "wx_prepay_" + payment.getPaymentNo(),
            "nonceStr", java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16),
            "timeStamp", String.valueOf(System.currentTimeMillis() / 1000),
            "package", "prepay_id=" + payment.getPaymentNo(),
            "signType", "RSA",
            "paySign", "stub_sign",
            "source", "stub"
        );
    }

    @Override
    public PaymentCallbackResult verifyAndParseCallback(String payload, Map<String, String> headers) {
        PaymentCallbackVerifier.VerifiedCallback verified = callbackVerifier.verify(getName(), payload, headers);
        JsonNode node = CallbackPayloadUtils.parseObject(objectMapper, getName(), verified.payload());
        String paymentNo = CallbackPayloadUtils.text(node, "out_trade_no", "paymentNo", "payment_no");
        if (paymentNo == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Missing payment reference in wechat callback payload");
        }
        String tradeState = CallbackPayloadUtils.text(node, "trade_state", "status");
        String targetStatus = switch (tradeState == null ? "" : tradeState.toUpperCase(Locale.ROOT)) {
            case "SUCCESS" -> PaymentStatus.SUCCESS.name();
            case "CLOSED", "REVOKED" -> PaymentStatus.CLOSED.name();
            default -> null;
        };
        String transactionId = CallbackPayloadUtils.text(node, "transaction_id", "transactionId", "transactionId");
        JsonNode amountNode = node.get("amount");
        BigDecimal amount = null;
        String currency = null;
        if (amountNode != null && amountNode.isObject()) {
            amount = CallbackPayloadUtils.centsToAmount(
                CallbackPayloadUtils.decimal(amountNode, "total", "payer_total"));
            currency = CallbackPayloadUtils.text(amountNode, "currency");
        }
        if (amount == null) {
            amount = CallbackPayloadUtils.decimal(node, "total_amount", "amount");
        }
        if (currency == null) {
            currency = CallbackPayloadUtils.text(node, "currency", "currency_code", "currencyCode");
        }
        currency = CallbackPayloadUtils.normalizeCurrency(currency);
        String merchantId = CallbackPayloadUtils.text(node, "merchantId", "merchant_id", "mchid", "mch_id");
        String tenantId = CallbackPayloadUtils.text(node, "tenantId", "tenant_id");
        String eventKey = CallbackPayloadUtils.eventKey(
            verified.provider(), paymentNo, targetStatus, transactionId, verified.payloadHash());
        return new PaymentCallbackResult(verified.provider(), paymentNo, targetStatus, transactionId,
            merchantId, amount, currency, tenantId, eventKey, verified.payloadHash());
    }

    @Override
    public Refund refund(Payment payment, BigDecimal amount, String reason) {
        requireMockEnabled("refund");
        log.info("[WechatPay] Refund {} for payment {} via mock", amount, payment.getPaymentNo());
        try {
            String url = mockUrl + "/v3/refund/domestic/refunds";
            int refundAmount = amount.multiply(new BigDecimal("100")).intValue();
            int totalAmount = payment.getAmount().multiply(new BigDecimal("100")).intValue();
            Map<String, Object> body = Map.of(
                "out_trade_no", payment.getPaymentNo(),
                "out_refund_no", "REF" + System.currentTimeMillis(),
                "amount", Map.of("refund", refundAmount, "total", totalAmount, "currency", "CNY")
            );
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            ResponseEntity<Map> response = restTemplate.postForEntity(url, new HttpEntity<>(body, headers), Map.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                Map<String, Object> respBody = response.getBody();
                String refundId = (String) respBody.get("refund_id");
                String status = (String) respBody.get("status");
                log.info("[WechatPay] Mock refund success for {}, refund_id={}", payment.getPaymentNo(), refundId);
                Refund refund = new Refund();
                refund.setPaymentId(payment.getId());
                refund.setRefundNo("REF" + System.currentTimeMillis());
                refund.setAmount(amount);
                refund.setCurrency(payment.getCurrency());
                refund.setStatus("SUCCESS".equals(status) ? "SUCCESS" : "PENDING");
                refund.setReason(reason);
                refund.setChannel(payment.getChannel());
                refund.setThirdPartyRefundId(refundId);
                return refund;
            }
        } catch (Exception e) {
            log.warn("[WechatPay] Mock refund failed for {}, falling back to null: {}", payment.getPaymentNo(), e.getMessage());
        }
        return null;
    }

    @Override
    public Map<String, Object> queryInstallmentPlans(Payment payment) {
        return Map.of("supported", false, "message", "WeChat Pay does not support installments");
    }

    @Override
    public String generatePblLink(Payment payment) {
        return "https://pay.example.com/pbl/wechat/" + payment.getPaymentNo();
    }

    private void requireMockEnabled(String operation) {
        if (!mockEnabled) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED,
                "WeChat Pay live PSP adapter is not configured; " + operation + " is disabled while mock mode is off");
        }
    }
}
