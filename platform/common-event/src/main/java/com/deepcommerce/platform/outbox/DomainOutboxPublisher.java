package com.deepcommerce.platform.outbox;

import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * Shared legacy-to-outbox adapter. All domain publishers route through
 * {@link OutboxWriter} so events always carry a stable event id, tenant ownership
 * and trace facts instead of constructing {@link OutboxEvent} rows directly.
 */
@Component
@RequiredArgsConstructor
public class DomainOutboxPublisher {

    private final OutboxWriter outboxWriter;
    private final ObjectMapper objectMapper;

    @Value("${spring.application.name:unknown-service}")
    private String sourceService;

    @Transactional
    public OutboxEvent publish(String aggregateType, String aggregateId, String eventType,
                               String destination, Map<String, Object> payload) {
        try {
            return publishRaw(aggregateType, aggregateId, eventType, destination,
                objectMapper.writeValueAsString(payload == null ? Map.of() : payload), payload);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Unable to serialize outbox event " + eventType, e);
        }
    }

    @Transactional
    public OutboxEvent publishRaw(String aggregateType, String aggregateId, String eventType,
                                  String destination, String payloadJson) {
        return publishRaw(aggregateType, aggregateId, eventType, destination, payloadJson, null);
    }

    private OutboxEvent publishRaw(String aggregateType, String aggregateId, String eventType,
                                   String destination, String payloadJson, Map<String, Object> payload) {
        String tenantId = TransactionScopeContext.get()
            .map(TransactionScope::getTenantId)
            .filter(value -> value != null && !value.isBlank())
            .orElseGet(() -> {
                if (payload != null && payload.get("tenantId") instanceof String value && !value.isBlank()) {
                    return value;
                }
                String fromMdc = TraceContext.getTenantId().orElse(null);
                return fromMdc != null && !fromMdc.isBlank() ? fromMdc : "default";
            });
        OutboxCreationFacts facts = new OutboxCreationFacts(
            tenantId,
            sourceService,
            null,
            TraceContext.getTraceId().orElseGet(TraceContext::getOrCreate),
            TraceContext.getReleaseId().orElse(null),
            TraceContext.getCorrelationId().orElse(null),
            TraceContext.getChannel().orElse(null),
            TraceContext.getStoreCode().orElse(null),
            TraceContext.getBizKey().orElse(null)
        );
        return outboxWriter.append(facts, aggregateType, aggregateId, eventType,
            payloadJson == null || payloadJson.isBlank() ? "{}" : payloadJson, destination);
    }
}
