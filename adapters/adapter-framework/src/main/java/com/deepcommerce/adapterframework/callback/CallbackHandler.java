package com.deepcommerce.adapterframework.callback;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxEvent;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Abstract callback handler template for all adapter webhooks.
 * Provides signature verification, IP whitelist, idempotency, and outbox enqueue.
 */
@Slf4j
@RequiredArgsConstructor
public abstract class CallbackHandler {

    private final MessageAuditRepository auditRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    protected abstract String vendor();

    protected abstract boolean verifySignature(String body, String signature);

    protected abstract Set<String> allowedIps();

    protected abstract String extractBizKey(Map<String, Object> payload);

    protected abstract String mapToEventType(Map<String, Object> payload);

    protected abstract Map<String, Object> normalizePayload(Map<String, Object> payload);

    @SneakyThrows
    public void handle(String body, String signature, String remoteIp) {
        // 1. IP whitelist
        if (!allowedIps().isEmpty() && !allowedIps().contains(remoteIp)) {
            log.warn("Callback from disallowed IP {} for {}", remoteIp, vendor());
            throw new DcException(DcErrorCode.INVALID_REQUEST, "IP not whitelisted");
        }

        // 2. Signature verification
        if (!verifySignature(body, signature)) {
            log.warn("Callback signature verification failed for {}", vendor());
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid signature");
        }

        Map<String, Object> payload = objectMapper.readValue(body, Map.class);
        String bizKey = extractBizKey(payload);
        String eventType = mapToEventType(payload);

        // 3. Idempotency: check duplicate within 24h
        LocalDateTime since = LocalDateTime.now().minusHours(24);
        List<MessageAudit> recent = auditRepository.findByVendorAndDirectionAndCreatedAtAfter(vendor(), "IN", since);
        boolean duplicate = recent.stream()
                .anyMatch(a -> bizKey.equals(a.getBizKey()) && body.equals(a.getPayload()));
        if (duplicate) {
            log.info("Duplicate callback ignored for {} bizKey={}", vendor(), bizKey);
            return;
        }

        // 4. Audit IN
        MessageAudit audit = new MessageAudit();
        audit.setVendor(vendor());
        audit.setDirection("IN");
        audit.setBizKey(bizKey);
        audit.setOperation(eventType);
        audit.setPayload(body);
        audit.setStatus("SUCCESS");
        auditRepository.save(audit);

        // 5. Normalize and enqueue to outbox
        Map<String, Object> normalized = normalizePayload(payload);
        OutboxEvent event = new OutboxEvent();
        event.setAggregateType(eventType);
        event.setAggregateId(bizKey);
        event.setEventType(eventType);
        event.setPayload(objectMapper.writeValueAsString(normalized));
        event.setTraceId(TraceContext.getOrCreate());
        outboxRepository.save(event);

        log.info("Callback accepted from {} for {} event={}", vendor(), bizKey, eventType);
    }
}
