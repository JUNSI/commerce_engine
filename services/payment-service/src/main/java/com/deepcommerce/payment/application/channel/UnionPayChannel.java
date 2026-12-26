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
public class UnionPayChannel implements PaymentChannel {
    private final PaymentRepository paymentRepository;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    @Value("${mock.unionpay.url:http://mock-pay-unionpay:8080}")
    private String mockUrl;

    @Override
    public String getName() { return "unionpay"; }

    @Override
    public Map<String, Object> initiate(Payment payment) {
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
    public Payment callback(String payload, Map<String, String> headers) {
        log.info("[UnionPay] Callback received, payload length={}", payload != null ? payload.length() : 0);
        try {
            JsonNode node = objectMapper.readTree(payload);
            String paymentNo = extractPaymentNo(node);
            if (paymentNo == null) {
                log.warn("[UnionPay] Cannot extract paymentNo from callback payload");
                return null;
            }
            Payment payment = paymentRepository.findByPaymentNo(paymentNo).orElse(null);
            if (payment == null) {
                log.warn("[UnionPay] Payment not found for paymentNo={}", paymentNo);
                return null;
            }
            String respCode = node.has("respCode") ? node.get("respCode").asText() : null;
            String respMsg = node.has("respMsg") ? node.get("respMsg").asText() : null;
            String queryId = node.has("queryId") ? node.get("queryId").asText() : null;
            updatePaymentStatus(payment, respCode, queryId);
            return payment;
        } catch (Exception e) {
            log.warn("[UnionPay] Callback parse failed: {}", e.getMessage());
            return null;
        }
    }

    private String extractPaymentNo(JsonNode node) {
        if (node.has("orderId")) return node.get("orderId").asText();
        if (node.has("out_trade_no")) return node.get("out_trade_no").asText();
        if (node.has("paymentNo")) return node.get("paymentNo").asText();
        return null;
    }

    private void updatePaymentStatus(Payment payment, String respCode, String queryId) {
        if (respCode == null) return;
        if ("00".equals(respCode)) {
            payment.setStatus(PaymentStatus.SUCCESS.name());
            payment.setPaidAt(LocalDateTime.now());
            if (queryId != null) payment.setThirdPartyTxId(queryId);
            log.info("[UnionPay] Payment {} marked as SUCCESS", payment.getPaymentNo());
        } else if ("03".equals(respCode) || "04".equals(respCode) || "05".equals(respCode)) {
            log.info("[UnionPay] Payment {} requires manual query: respCode={}", payment.getPaymentNo(), respCode);
        } else {
            payment.setStatus(PaymentStatus.CLOSED.name());
            log.info("[UnionPay] Payment {} marked as CLOSED, respCode={}", payment.getPaymentNo(), respCode);
        }
    }

    @Override
    public Refund refund(Payment payment, BigDecimal amount, String reason, String refundNo) {
        log.info("[UnionPay] Refund {} for payment {} via mock", amount, payment.getPaymentNo());
        try {
            String url = mockUrl + "/gateway/api/refund.do";
            int txnAmt = amount.multiply(new BigDecimal("100")).intValueExact();
            Map<String, Object> body = Map.of(
                "orderId", refundNo,
                "origQryId", payment.getThirdPartyTxId() != null ? payment.getThirdPartyTxId() : payment.getPaymentNo(),
                "txnAmt", String.valueOf(txnAmt),
                "currencyCode", "156"
            );
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            ResponseEntity<Map> response = restTemplate.postForEntity(url, new HttpEntity<>(body, headers), Map.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                var result = response.getBody();
                if (!"00".equals(result.get("respCode")) || !refundNo.equals(result.get("orderId"))) {
                    return null;
                }
                Refund refund = new Refund();
                refund.setPaymentId(payment.getId());
                refund.setRefundNo(refundNo);
                refund.setAmount(amount);
                refund.setCurrency(payment.getCurrency());
                refund.setStatus("SUCCESS");
                refund.setReason(reason);
                refund.setChannel(payment.getChannel());
                refund.setThirdPartyRefundId((String) result.get("queryId"));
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
}
