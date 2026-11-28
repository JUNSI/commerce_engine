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
public class AlipayChannel implements PaymentChannel {
    private final PaymentRepository paymentRepository;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() { return "alipay"; }

    @Override
    public Map<String, Object> initiate(Payment payment) {
        log.info("[Alipay] Initiate payment {}", payment.getPaymentNo());
        return Map.of(
            "tradeNo", payment.getPaymentNo(),
            "qrCode", "https://qr.alipay.com/stub_" + payment.getPaymentNo(),
            "form", "<form>stub</form>"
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
    public Refund refund(Payment payment, BigDecimal amount, String reason) {
        log.info("[Alipay] Refund {} for payment {}", amount, payment.getPaymentNo());
        // TODO(P2): 调用支付宝退款API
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
