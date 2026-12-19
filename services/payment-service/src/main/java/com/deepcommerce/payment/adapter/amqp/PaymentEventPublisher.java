package com.deepcommerce.payment.adapter.amqp;

import com.deepcommerce.platform.outbox.OutboxEvent;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Payment domain event publisher using the Outbox pattern.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEventPublisher {

    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    @SneakyThrows
    private void saveEvent(String eventType, String aggregateId, Map<String, Object> payload) {
        OutboxEvent event = new OutboxEvent();
        event.setAggregateType("payment");
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayload(objectMapper.writeValueAsString(payload));
        event.setDestination("payment.events");
        outboxRepository.save(event);
        log.debug("Outbox event saved: type={} aggregateId={}", eventType, aggregateId);
    }

    public void publishPaymentCreated(String paymentNo, String orderNo, BigDecimal amount, String currency) {
        log.info("Publishing payment.created for {}", paymentNo);
        saveEvent("payment.created.v1", paymentNo, Map.of(
                "paymentNo", paymentNo,
                "orderNo", orderNo,
                "amount", amount,
                "currency", currency,
                "traceId", TraceContext.getOrCreate()
        ));
    }

    public void publishPaymentInitiated(String paymentNo, String channel) {
        log.info("Publishing payment.initiated for {}", paymentNo);
        saveEvent("payment.initiated.v1", paymentNo, Map.of(
                "paymentNo", paymentNo,
                "channel", channel
        ));
    }

    public void publishPaymentPaid(String paymentNo, String orderNo, String thirdPartyTxId) {
        log.info("Publishing payment.paid for {}", paymentNo);
        saveEvent("payment.paid.v1", paymentNo, Map.of(
                "paymentNo", paymentNo,
                "orderNo", orderNo,
                "thirdPartyTxId", thirdPartyTxId
        ));
    }

    public void publishPaymentFailed(String paymentNo, String reason) {
        log.info("Publishing payment.failed for {} reason {}", paymentNo, reason);
        saveEvent("payment.failed.v1", paymentNo, Map.of(
                "paymentNo", paymentNo,
                "reason", reason
        ));
    }

    public void publishPaymentClosed(String paymentNo) {
        log.info("Publishing payment.closed for {}", paymentNo);
        saveEvent("payment.closed.v1", paymentNo, Map.of("paymentNo", paymentNo));
    }

    public void publishRefundRequested(String paymentNo, String refundNo, BigDecimal amount, String channel) {
        log.info("Publishing refund.requested for {} refund {} channel {}", paymentNo, refundNo, channel);
        saveEvent("refund.requested.v1", paymentNo, Map.of(
                "paymentNo", paymentNo,
                "refundNo", refundNo,
                "amount", amount,
                "channel", channel
        ));
    }

    public void publishPaymentRefunded(String paymentNo, String refundNo, BigDecimal amount) {
        log.info("Publishing payment.refunded for {} refund {}", paymentNo, refundNo);
        saveEvent("payment.refunded.v1", paymentNo, Map.of(
                "paymentNo", paymentNo,
                "refundNo", refundNo,
                "amount", amount
        ));
    }

    public void publishPaymentPreauthorized(String paymentNo, String orderNo, BigDecimal amount) {
        log.info("Publishing payment.preauthorized for {}", paymentNo);
        saveEvent("payment.preauthorized.v1", paymentNo, Map.of(
                "paymentNo", paymentNo,
                "orderNo", orderNo,
                "amount", amount
        ));
    }

    public void publishPaymentPreauthCancelled(String paymentNo) {
        log.info("Publishing payment.preauth.cancelled for {}", paymentNo);
        saveEvent("payment.preauth.cancelled.v1", paymentNo, Map.of("paymentNo", paymentNo));
    }

    public void publishSettlementRecorded(String paymentNo, String intentNo, String quoteNo, String orderNo,
                                          BigDecimal amount, String currency, String merchantId,
                                          String tenantId, String providerReference,
                                          String policyReleaseId, String policyVersion) {
        log.info("Publishing payment.settlement.recorded for {} intent {}", paymentNo, intentNo);
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("paymentNo", paymentNo);
        payload.put("intentNo", intentNo);
        payload.put("quoteNo", quoteNo == null ? "" : quoteNo);
        payload.put("orderNo", orderNo == null ? "" : orderNo);
        payload.put("amount", amount);
        payload.put("currency", currency);
        payload.put("merchantId", merchantId);
        payload.put("tenantId", tenantId);
        payload.put("providerReference", providerReference == null ? "" : providerReference);
        payload.put("policyReleaseId", policyReleaseId == null ? "" : policyReleaseId);
        payload.put("policyVersion", policyVersion == null ? "" : policyVersion);
        payload.put("traceId", TraceContext.getOrCreate());
        payload.put("source", "payment-runtime");
        saveEvent("payment.settlement.recorded.v1", paymentNo, payload);
    }
}
