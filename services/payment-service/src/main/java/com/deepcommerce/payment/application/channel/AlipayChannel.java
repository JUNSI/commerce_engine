package com.deepcommerce.payment.application.channel;

import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentStatus;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class AlipayChannel implements PaymentChannel {
    private final PaymentRepository paymentRepository;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    @Value("${mock.alipay.url:http://mock-pay-alipay:8080}")
    private String mockUrl;

    @Override
    public String getName() { return "alipay"; }

    @Override
    public Map<String, Object> initiate(Payment payment) {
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
        // Fallback to stub
        return Map.of(
            "tradeNo", payment.getPaymentNo(),
            "qrCode", "https://qr.alipay.com/stub_" + payment.getPaymentNo(),
            "form", "<form>stub</form>",
            "source", "stub"
        );
    }

    @Override
    public Payment callback(String payload, Map<String, String> headers) {
        log.info("[Alipay] Callback received, payload length={}", payload != null ? payload.length() : 0);
        try {
            JsonNode node = objectMapper.readTree(payload);
            String paymentNo = extractPaymentNo(node);
            if (paymentNo == null) {
                log.warn("[Alipay] Cannot extract paymentNo from callback payload");
                return null;
            }
            Payment payment = paymentRepository.findByPaymentNo(paymentNo).orElse(null);
            if (payment == null) {
                log.warn("[Alipay] Payment not found for paymentNo={}", paymentNo);
                return null;
            }
            String tradeStatus = node.has("trade_status") ? node.get("trade_status").asText() : null;
            if (tradeStatus == null) {
                tradeStatus = node.has("status") ? node.get("status").asText() : null;
            }
            String tradeNo = node.has("trade_no") ? node.get("trade_no").asText() :
                    (node.has("transaction_id") ? node.get("transaction_id").asText() : null);
            updatePaymentStatus(payment, tradeStatus, tradeNo);
            return payment;
        } catch (Exception e) {
            log.warn("[Alipay] Callback parse failed: {}", e.getMessage());
            return null;
        }
    }

    private String extractPaymentNo(JsonNode node) {
        if (node.has("out_trade_no")) return node.get("out_trade_no").asText();
        if (node.has("paymentNo")) return node.get("paymentNo").asText();
        return null;
    }

    private void updatePaymentStatus(Payment payment, String tradeStatus, String tradeNo) {
        if (tradeStatus == null) return;
        switch (tradeStatus) {
            case "TRADE_SUCCESS", "TRADE_FINISHED" -> {
                payment.setStatus(PaymentStatus.SUCCESS.name());
                payment.setPaidAt(LocalDateTime.now());
                if (tradeNo != null) payment.setThirdPartyTxId(tradeNo);
                log.info("[Alipay] Payment {} marked as SUCCESS", payment.getPaymentNo());
            }
            case "TRADE_CLOSED" -> {
                payment.setStatus(PaymentStatus.CLOSED.name());
                log.info("[Alipay] Payment {} marked as CLOSED", payment.getPaymentNo());
            }
            case "WAIT_BUYER_PAY" -> log.info("[Alipay] Payment {} still waiting for buyer pay", payment.getPaymentNo());
            default -> log.warn("[Alipay] Unknown trade_status: {}", tradeStatus);
        }
    }

    @Override
    public Refund refund(Payment payment, BigDecimal amount, String reason, String refundNo) {
        log.info("[Alipay] Refund {} for payment {} via mock", amount, payment.getPaymentNo());
        try {
            String url = mockUrl + "/gateway.do?method=alipay.trade.refund";
            Map<String, Object> bizContent = Map.of(
                "out_trade_no", payment.getPaymentNo(),
                "out_request_no", refundNo,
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
                    refund.setRefundNo(refundNo);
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
}
