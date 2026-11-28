package com.deepcommerce.payment.application.channel;

import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentStatus;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class WechatPayChannel implements PaymentChannel {
    private final PaymentRepository paymentRepository;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() { return "wechat-pay"; }

    @Override
    public Map<String, Object> initiate(Payment payment) {
        log.info("[WechatPay] Initiate payment {}", payment.getPaymentNo());
        return Map.of(
            "appId", "wx_app_id",
            "prepayId", "wx_prepay_" + payment.getPaymentNo(),
            "nonceStr", java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16),
            "timeStamp", String.valueOf(System.currentTimeMillis() / 1000),
            "package", "prepay_id=" + payment.getPaymentNo(),
            "signType", "RSA",
            "paySign", "stub_sign"
        );
    }

    @Override
    public Payment callback(String payload, Map<String, String> headers) {
        log.info("[WechatPay] Callback received, payload length={}", payload != null ? payload.length() : 0);
        try {
            JsonNode node = objectMapper.readTree(payload);
            // WeChat Pay V3 notification: resource.ciphertext needs decryption
            // Skeleton phase: attempt plaintext fallback first
            String paymentNo = extractPaymentNo(node);
            if (paymentNo == null) {
                log.warn("[WechatPay] Cannot extract paymentNo from callback payload");
                return null;
            }
            Payment payment = paymentRepository.findByPaymentNo(paymentNo).orElse(null);
            if (payment == null) {
                log.warn("[WechatPay] Payment not found for paymentNo={}", paymentNo);
                return null;
            }
            String tradeState = node.has("trade_state") ? node.get("trade_state").asText() : null;
            if (tradeState == null) {
                tradeState = node.has("status") ? node.get("status").asText() : null;
            }
            String transactionId = node.has("transaction_id") ? node.get("transaction_id").asText() : null;
            updatePaymentStatus(payment, tradeState, transactionId);
            return payment;
        } catch (Exception e) {
            log.warn("[WechatPay] Callback parse failed: {}", e.getMessage());
            return null;
        }
    }

    private String extractPaymentNo(JsonNode node) {
        if (node.has("out_trade_no")) return node.get("out_trade_no").asText();
        if (node.has("paymentNo")) return node.get("paymentNo").asText();
        // Try nested resource structure for WeChat V3
        if (node.has("resource") && node.get("resource").has("ciphertext")) {
            // TODO(P2): decrypt ciphertext to extract out_trade_no
            return null;
        }
        return null;
    }

    private void updatePaymentStatus(Payment payment, String tradeState, String transactionId) {
        if (tradeState == null) return;
        switch (tradeState) {
            case "SUCCESS" -> {
                payment.setStatus(PaymentStatus.SUCCESS.name());
                payment.setPaidAt(LocalDateTime.now());
                if (transactionId != null) payment.setThirdPartyTxId(transactionId);
                log.info("[WechatPay] Payment {} marked as SUCCESS", payment.getPaymentNo());
            }
            case "CLOSED", "REVOKED" -> {
                payment.setStatus(PaymentStatus.CLOSED.name());
                log.info("[WechatPay] Payment {} marked as CLOSED", payment.getPaymentNo());
            }
            case "NOTPAY", "USERPAYING" -> log.info("[WechatPay] Payment {} still in progress: {}", payment.getPaymentNo(), tradeState);
            default -> log.warn("[WechatPay] Unknown trade_state: {}", tradeState);
        }
    }

    @Override
    public Refund refund(Payment payment, BigDecimal amount, String reason) {
        log.info("[WechatPay] Refund {} for payment {}", amount, payment.getPaymentNo());
        // TODO(P2): 调用微信退款API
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
}
