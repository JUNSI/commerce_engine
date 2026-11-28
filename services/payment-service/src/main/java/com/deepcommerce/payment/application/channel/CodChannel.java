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
public class CodChannel implements PaymentChannel {
    private final PaymentRepository paymentRepository;
    private final ObjectMapper objectMapper;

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
    public Payment callback(String payload, Map<String, String> headers) {
        log.info("[COD] Callback received, payload length={}", payload != null ? payload.length() : 0);
        // COD callbacks are typically triggered by delivery confirmation or manual admin action
        try {
            JsonNode node = objectMapper.readTree(payload);
            String paymentNo = node.has("paymentNo") ? node.get("paymentNo").asText() :
                    (node.has("out_trade_no") ? node.get("out_trade_no").asText() : null);
            if (paymentNo == null) {
                log.warn("[COD] Cannot extract paymentNo from callback payload");
                return null;
            }
            Payment payment = paymentRepository.findByPaymentNo(paymentNo).orElse(null);
            if (payment == null) {
                log.warn("[COD] Payment not found for paymentNo={}", paymentNo);
                return null;
            }
            String status = node.has("status") ? node.get("status").asText() : null;
            if ("DELIVERED".equalsIgnoreCase(status) || "PAID".equalsIgnoreCase(status)) {
                payment.setStatus(PaymentStatus.SUCCESS.name());
                payment.setPaidAt(LocalDateTime.now());
                log.info("[COD] Payment {} marked as SUCCESS on delivery", payment.getPaymentNo());
            } else if ("CANCELLED".equalsIgnoreCase(status) || "RETURNED".equalsIgnoreCase(status)) {
                payment.setStatus(PaymentStatus.CLOSED.name());
                log.info("[COD] Payment {} marked as CLOSED", payment.getPaymentNo());
            }
            return payment;
        } catch (Exception e) {
            log.warn("[COD] Callback parse failed: {}", e.getMessage());
            return null;
        }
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
