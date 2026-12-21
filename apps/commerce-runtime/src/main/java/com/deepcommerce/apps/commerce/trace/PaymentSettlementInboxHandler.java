package com.deepcommerce.apps.commerce.trace;

import com.deepcommerce.platform.consumer.InboxEventHandler;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.cloudevents.CloudEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Commerce inbox consumer for payment settlement outbox events. Converts the
 * durable payment event into a tenant-scoped commerce transaction trace without
 * synchronous cross-service trace writes.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentSettlementInboxHandler implements InboxEventHandler {

    public static final String EVENT_TYPE = "payment.settlement.recorded.v1";
    private static final String HANDLER_NAME = "commerce-payment-settlement-trace";

    private final TraceService traceService;
    private final ObjectMapper objectMapper;

    @Override
    public String handlerName() {
        return HANDLER_NAME;
    }

    @Override
    public Set<String> eventTypes() {
        return Set.of(EVENT_TYPE);
    }

    @Override
    public void handle(CloudEvent event) throws Exception {
        JsonNode data = event.getData() == null ? null : objectMapper.readTree(event.getData().toBytes());
        String extensionTenant = extension(event, "tenantid");
        String tenantId = firstNonBlank(extensionTenant, text(data, "tenantId"));
        if (tenantId == null) {
            throw new IllegalArgumentException("payment settlement event has no tenant scope");
        }
        if ("group".equalsIgnoreCase(tenantId)) {
            throw new IllegalArgumentException("Group workspace cannot record commercial payment traces");
        }
        String paymentNo = text(data, "paymentNo");
        String intentNo = text(data, "intentNo");
        String quoteNo = text(data, "quoteNo");
        String orderNo = text(data, "orderNo");
        String reference = firstNonBlank(orderNo, quoteNo, paymentNo, intentNo, event.getId());
        if (reference == null) {
            throw new IllegalArgumentException("payment settlement event has no reference");
        }
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "paymentNo", paymentNo);
        putIfPresent(details, "intentNo", intentNo);
        putIfPresent(details, "quoteNo", quoteNo);
        putIfPresent(details, "orderNo", orderNo);
        putIfPresent(details, "amount", text(data, "amount"));
        putIfPresent(details, "currency", text(data, "currency"));
        putIfPresent(details, "merchantId", text(data, "merchantId"));
        putIfPresent(details, "providerReference", text(data, "providerReference"));
        putIfPresent(details, "policyReleaseId", text(data, "policyReleaseId"));
        putIfPresent(details, "policyVersion", text(data, "policyVersion"));
        putIfPresent(details, "source", firstNonBlank(text(data, "source"), "payment-runtime"));
        putIfPresent(details, "eventId", event.getId());
        putIfPresent(details, "eventType", event.getType());

        String eventTraceId = extension(event, "traceid");
        if (eventTraceId != null) {
            TraceContext.setTraceId(eventTraceId);
        }
        TraceContext.setTenantId(tenantId);
        try {
            traceService.record(tenantId, reference, "payment-runtime", "Payment", "payment-settlement",
                "success", "Payment settlement recorded via outbox event", details);
        } finally {
            TraceContext.clear();
        }
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null && !String.valueOf(value).isBlank()) {
            details.put(key, value);
        }
    }

    private static String extension(CloudEvent event, String name) {
        if (event == null || event.getExtension(name) == null) {
            return null;
        }
        String value = String.valueOf(event.getExtension(name)).trim();
        return value.isEmpty() ? null : value;
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) {
            return null;
        }
        String value = node.path(field).asText();
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
