package com.deepcommerce.payment.adapter.amqp;

import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.platform.outbox.OutboxCreationFacts;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Payment domain event publisher using the trusted OutboxWriter path. Every event carries
 * stable event id, tenant ownership and tracing facts; no direct OutboxEvent construction.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEventPublisher {

    private static final String AGGREGATE_TYPE = "payment";
    private static final String DESTINATION = "payment.events";

    private final OutboxWriter outboxWriter;
    private final PaymentRepository paymentRepository;
    private final ObjectMapper objectMapper;

    @Value("${spring.application.name:payment-runtime}")
    private String sourceService;

    private String resolveTenant(String paymentNo, Map<String, Object> payload) {
        var scope = TransactionScopeContext.get().map(TransactionScope::getTenantId)
            .filter(tenant -> tenant != null && !tenant.isBlank());
        if (scope.isPresent()) {
            return scope.get();
        }
        if (payload != null && payload.get("tenantId") instanceof String tenant && !tenant.isBlank()) {
            return tenant;
        }
        if (paymentNo != null && !paymentNo.isBlank()) {
            String viaPayment = paymentRepository.findByPaymentNo(paymentNo)
                .map(Payment::getTenantId)
                .filter(tenant -> tenant != null && !tenant.isBlank())
                .orElse(null);
            if (viaPayment != null) {
                return viaPayment;
            }
        }
        return "default";
    }

    @SneakyThrows
    private void saveEvent(String eventType, String aggregateId, Map<String, Object> payload) {
        String payloadJson = objectMapper.writeValueAsString(payload);
        String tenantId = resolveTenant(aggregateId, payload);
        String traceId = TraceContext.getTraceId().orElseGet(TraceContext::getOrCreate);
        OutboxCreationFacts facts = new OutboxCreationFacts(
            tenantId,
            sourceService,
            null,
            traceId,
            TraceContext.getReleaseId().orElse(null),
            TraceContext.getCorrelationId().orElse(null),
            TraceContext.getChannel().orElse(null),
            TraceContext.getStoreCode().orElse(null),
            TraceContext.getBizKey().orElse(null)
        );
        outboxWriter.append(facts, AGGREGATE_TYPE, aggregateId, eventType, payloadJson, DESTINATION);
        log.debug("Outbox event saved: type={} aggregateId={} tenant={}", eventType, aggregateId, tenantId);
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
        Map<String, Object> payload = new LinkedHashMap<>();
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
