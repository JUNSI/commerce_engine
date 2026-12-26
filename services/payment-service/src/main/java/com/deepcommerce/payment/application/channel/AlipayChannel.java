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
public class AlipayChannel implements PaymentChannel {
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;
    private final PaymentCallbackVerifier callbackVerifier;

    @Value("${mock.alipay.url:http://mock-pay-alipay:8080}")
    private String mockUrl;

    @Value("${ce.payment.mock.enabled:false}")
    private boolean mockEnabled;

    @Override
    public String getName() { return "alipay"; }

    @Override
    public Map<String, Object> initiate(Payment payment) {
        requireMockEnabled("initiate");
        log.info("[Alipay] Initiate payment {} via mock", payment.getPaymentNo());
        try {
            String url = mockUrl + "/gateway.do?method=alipay.trade.precreate";
            Map<String, Object> bizContent = Map.of(
                "out_trade_no", payment.getPaymentNo(),
                "total_amount", payment.getAmount().toString(),
                "subject", "DEEP Commerce Payment",
                "body", "Order payment for " + payment.getOrderNo()
            );
            Map<String, Object> body = Map.of(
                "method", "alipay.trade.precreate",
                "biz_content", bizContent
            );
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            ResponseEntity<Map> response = restTemplate.postForEntity(url, new HttpEntity<>(body, headers), Map.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                Map<String, Object> respBody = response.getBody();
                Map<String, Object> alipayResp = (Map<String, Object>) respBody.get("alipay_trade_precreate_response");
                if (alipayResp != null && "10000".equals(alipayResp.get("code"))) {
                    String qrCode = (String) alipayResp.get("qr_code");
                    log.info("[Alipay] Mock initiate success for {}, qr_code={}", payment.getPaymentNo(), qrCode);
                    return Map.of(
                        "tradeNo", payment.getPaymentNo(),
                        "qrCode", qrCode != null ? qrCode : "https://qr.alipay.com/stub_" + payment.getPaymentNo(),
                        "form", "<form>mock</form>",
                        "source", "mock"
                    );
                }
            }
        } catch (Exception e) {
            log.warn("[Alipay] Mock initiate failed for {}, falling back to stub: {}", payment.getPaymentNo(), e.getMessage());
        }
        // Fallback to stub only while mock mode is explicitly enabled.
        return Map.of(
            "tradeNo", payment.getPaymentNo(),
            "qrCode", "https://qr.alipay.com/stub_" + payment.getPaymentNo(),
            "form", "<form>stub</form>",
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
                "Missing payment reference in alipay callback payload");
        }
        String tradeStatus = CallbackPayloadUtils.text(node, "trade_status", "status");
        String targetStatus = switch (tradeStatus == null ? "" : tradeStatus.toUpperCase(Locale.ROOT)) {
            case "TRADE_SUCCESS", "TRADE_FINISHED", "SUCCESS" -> PaymentStatus.SUCCESS.name();
            case "TRADE_CLOSED", "CLOSED" -> PaymentStatus.CLOSED.name();
            default -> null;
        };
        String tradeNo = CallbackPayloadUtils.text(node, "trade_no", "transaction_id", "transactionId");
        BigDecimal amount = CallbackPayloadUtils.decimal(node, "total_amount", "amount");
        String currency = CallbackPayloadUtils.normalizeCurrency(
            CallbackPayloadUtils.text(node, "currency", "currency_code", "currencyCode"));
        String merchantId = CallbackPayloadUtils.text(
            node, "merchantId", "merchant_id", "seller_id", "sellerId", "mchid");
        String tenantId = CallbackPayloadUtils.text(node, "tenantId", "tenant_id");
        String eventKey = CallbackPayloadUtils.eventKey(
            verified.provider(), paymentNo, targetStatus, tradeNo, verified.payloadHash());
        return new PaymentCallbackResult(verified.provider(), paymentNo, targetStatus, tradeNo,
            merchantId, amount, currency, tenantId, eventKey, verified.payloadHash());
    }

    @Override
    public Refund refund(Payment payment, BigDecimal amount, String reason) {
        requireMockEnabled("refund");
        log.info("[Alipay] Refund {} for payment {} via mock", amount, payment.getPaymentNo());
        try {
            String url = mockUrl + "/gateway.do?method=alipay.trade.refund";
            Map<String, Object> bizContent = Map.of(
                "out_trade_no", payment.getPaymentNo(),
                "refund_amount", amount.toString()
            );
            Map<String, Object> body = Map.of(
                "method", "alipay.trade.refund",
                "biz_content", bizContent
            );
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            ResponseEntity<Map> response = restTemplate.postForEntity(url, new HttpEntity<>(body, headers), Map.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                Map<String, Object> respBody = response.getBody();
                Map<String, Object> alipayResp = (Map<String, Object>) respBody.get("alipay_trade_refund_response");
                if (alipayResp != null && "10000".equals(alipayResp.get("code"))) {
                    log.info("[Alipay] Mock refund success for {}", payment.getPaymentNo());
                    Refund refund = new Refund();
                    refund.setPaymentId(payment.getId());
                    refund.setRefundNo("REF" + System.currentTimeMillis());
                    refund.setAmount(amount);
                    refund.setCurrency(payment.getCurrency());
                    refund.setStatus("SUCCESS");
                    refund.setReason(reason);
                    refund.setChannel(payment.getChannel());
                    refund.setThirdPartyRefundId((String) alipayResp.get("trade_no"));
                    return refund;
                }
            }
        } catch (Exception e) {
            log.warn("[Alipay] Mock refund failed for {}, falling back to null: {}", payment.getPaymentNo(), e.getMessage());
        }
        return null;
    }

    @Override
    public Map<String, Object> queryInstallmentPlans(Payment payment) {
        return Map.of(
            "supported", true,
            "plans", java.util.List.of(
                Map.of("periods", 3, "feeRate", "0.023", "perPeriod", payment.getAmount().multiply(new BigDecimal("0.34")).setScale(2, java.math.RoundingMode.HALF_UP)),
                Map.of("periods", 6, "feeRate", "0.045", "perPeriod", payment.getAmount().multiply(new BigDecimal("0.17")).setScale(2, java.math.RoundingMode.HALF_UP)),
                Map.of("periods", 12, "feeRate", "0.075", "perPeriod", payment.getAmount().multiply(new BigDecimal("0.09")).setScale(2, java.math.RoundingMode.HALF_UP))
            )
        );
    }

    @Override
    public String generatePblLink(Payment payment) {
        return "https://pay.example.com/pbl/alipay/" + payment.getPaymentNo();
    }

    private void requireMockEnabled(String operation) {
        if (!mockEnabled) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED,
                "Alipay live PSP adapter is not configured; " + operation + " is disabled while mock mode is off");
        }
    }
}
