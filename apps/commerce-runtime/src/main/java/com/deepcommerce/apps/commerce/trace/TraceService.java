package com.deepcommerce.apps.commerce.trace;

import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TraceService {

    private final TraceEventRepository repository;
    private final ObjectMapper objectMapper;

    @Transactional
    public TraceEvent record(String tenantId, String referenceId, String source, String stage,
                             String stageKey, String status, String message, Map<String, Object> details) {
        if ("group".equalsIgnoreCase(tenantId)) {
            throw new com.deepcommerce.platform.error.DcException(
                com.deepcommerce.platform.error.DcErrorCode.FORBIDDEN,
                "Group workspace cannot record commercial trace events");
        }
        TraceEvent event = new TraceEvent();
        event.setEventKey("evt-" + UUID.randomUUID().toString().substring(0, 12));
        event.setTraceId(TraceContext.getTraceId().orElseGet(TraceContext::getOrCreate));
        event.setTenantId(tenantId);
        event.setReferenceId(referenceId == null ? "unknown" : referenceId);
        event.setSource(source == null ? "commerce-runtime" : source);
        event.setStage(stage);
        event.setStageKey(stageKey);
        event.setStatus(status);
        event.setMessage(message);
        try {
            event.setDetailsJson(details == null ? "{}" : objectMapper.writeValueAsString(sanitizeDetails(details)));
        } catch (Exception e) {
            event.setDetailsJson("{}");
        }
        event.setOccurredAt(LocalDateTime.now());
        return repository.save(event);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> query(String tenantId, String reference) {
        if ("group".equalsIgnoreCase(tenantId)) {
            throw new com.deepcommerce.platform.error.DcException(
                com.deepcommerce.platform.error.DcErrorCode.FORBIDDEN,
                "Group workspace cannot read commercial transaction traces");
        }
        List<TraceEvent> events = new ArrayList<>();
        if (reference != null && !reference.isBlank()) {
            Map<Long, TraceEvent> merged = new LinkedHashMap<>();
            for (TraceEvent event : repository.findByTenantIdAndReferenceIdOrderByOccurredAtAsc(tenantId, reference)) {
                merged.put(event.getId(), event);
            }
            for (TraceEvent event : repository.findByTenantIdAndTraceIdOrderByOccurredAtAsc(tenantId, reference)) {
                merged.put(event.getId(), event);
            }
            // Original references may appear inside details of events recorded under another
            // reference (e.g. payment events recorded under orderNo must be reachable by
            // paymentNo / intentNo / quoteNo / commandId).
            for (TraceEvent event : repository.findByTenantIdOrderByOccurredAtAsc(tenantId)) {
                String details = event.getDetailsJson();
                if (details != null && details.contains(reference)) {
                    merged.put(event.getId(), event);
                }
            }
            events.addAll(merged.values());
            events.sort((a, b) -> {
                if (a.getOccurredAt() == null && b.getOccurredAt() == null) return Long.compare(a.getId(), b.getId());
                if (a.getOccurredAt() == null) return -1;
                if (b.getOccurredAt() == null) return 1;
                int cmp = a.getOccurredAt().compareTo(b.getOccurredAt());
                return cmp != 0 ? cmp : Long.compare(a.getId(), b.getId());
            });
        }
        List<Map<String, Object>> eventViews = new ArrayList<>();
        Map<String, Object> outcome = new LinkedHashMap<>();
        String orderNo = null;
        String quoteNo = null;
        String paymentNo = null;
        String intentNo = null;
        Object totalAmount = null;
        String outcomeType = "success";
        String outcomeMessage = "Transaction completed successfully";
        String latestStatus = "success";
        String latestStage = "Order";
        List<String> allowedActions = List.of();
        Map<String, Object> allDetails = new LinkedHashMap<>();
        String traceId = TraceContext.getTraceId().orElse(null);

        for (TraceEvent event : events) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", event.getEventKey());
            view.put("stage", event.getStage());
            view.put("stageKey", event.getStageKey());
            view.put("status", event.getStatus());
            view.put("timestamp", event.getOccurredAt() == null ? "" : event.getOccurredAt().toString());
            view.put("message", event.getMessage());
            Map<String, Object> details = parseDetails(event.getDetailsJson());
            if (!details.isEmpty()) {
                Map<String, String> stringDetails = new LinkedHashMap<>();
                details.forEach((k, v) -> stringDetails.put(k, v == null ? "" : String.valueOf(v)));
                view.put("details", stringDetails);
                allDetails.putAll(details);
            }
            eventViews.add(view);
            latestStatus = event.getStatus();
            latestStage = event.getStageKey();
            traceId = event.getTraceId() != null ? event.getTraceId() : traceId;
            if (details.get("orderNo") != null) orderNo = String.valueOf(details.get("orderNo"));
            if (details.get("quoteNo") != null) quoteNo = String.valueOf(details.get("quoteNo"));
            if (details.get("paymentNo") != null) paymentNo = String.valueOf(details.get("paymentNo"));
            if (details.get("intentNo") != null) intentNo = String.valueOf(details.get("intentNo"));
            if (details.get("totalAmount") != null) totalAmount = details.get("totalAmount");
            if (details.get("allowedActions") instanceof List<?> list) {
                allowedActions = list.stream().map(String::valueOf).toList();
            }
            outcomeMessage = event.getMessage() != null ? event.getMessage() : outcomeMessage;
        }

        if (events.isEmpty()) {
            outcomeType = "pending";
            outcomeMessage = "No trace events found for reference";
        } else if ("failure".equals(latestStatus)) {
            outcomeType = "failure";
        } else if ("timeout".equals(latestStatus)) {
            outcomeType = "timeout";
        } else if ("unknown".equals(latestStatus)) {
            outcomeType = "paymentUnknown";
        } else if ("pending".equals(latestStatus)) {
            outcomeType = "payment".equals(latestStage) ? "paymentUnknown" : "pendingConfirmation";
            if (allowedActions.isEmpty()) {
                allowedActions = List.of("SAVE_BASKET", "QUERY_ORIGINAL_REFERENCE", "CREATE_PENDING_CONFIRMATION");
            }
        } else if ("success".equals(latestStatus)) {
            outcomeType = "success";
        }
        outcome.put("type", outcomeType);
        outcome.put("message", outcomeMessage);
        outcome.put("allowedActions", allowedActions);
        outcome.put("orderNo", orderNo);
        outcome.put("quoteNo", quoteNo);
        outcome.put("paymentNo", paymentNo);
        outcome.put("intentNo", intentNo);
        outcome.put("traceId", traceId);
        if (allDetails.get("policyReleaseId") != null) outcome.put("policyReleaseId", allDetails.get("policyReleaseId"));
        if (allDetails.get("policyVersion") != null) outcome.put("policyVersion", allDetails.get("policyVersion"));
        if (totalAmount != null) {
            try {
                outcome.put("totalAmount", new java.math.BigDecimal(String.valueOf(totalAmount)));
            } catch (NumberFormatException ignored) {
                // ignore non numeric total
            }
        }
        outcome.put("createdAt", events.isEmpty() ? null : events.get(0).getOccurredAt() == null
            ? null : events.get(0).getOccurredAt().toString());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reference", reference);
        result.put("tenantId", tenantId);
        result.put("traceId", traceId);
        result.put("events", eventViews);
        result.put("outcome", outcome);
        result.put("details", allDetails);
        return result;
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> sanitizeDetails(Map<String, Object> details) {
        Map<String, Object> safe = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : details.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey();
            String normalized = key.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
            if (isSensitiveKey(normalized)) {
                safe.put(key, "[REDACTED]");
            } else {
                safe.put(key, sanitizeValue(entry.getValue()));
            }
        }
        return safe;
    }

    private Object sanitizeValue(Object value) {
        if (value == null) return null;
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                String normalized = key.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
                if (isSensitiveKey(normalized)) {
                    nested.put(key, "[REDACTED]");
                } else {
                    nested.put(key, sanitizeValue(entry.getValue()));
                }
            }
            return nested;
        }
        if (value instanceof List<?> list) {
            List<Object> sanitized = new ArrayList<>();
            for (Object item : list) sanitized.add(sanitizeValue(item));
            return sanitized;
        }
        if (value instanceof CharSequence text) {
            return redactText(text.toString());
        }
        return value;
    }

    private static boolean isSensitiveKey(String normalizedKey) {
        if (normalizedKey.isEmpty()) return false;
        for (String token : new String[]{"token", "secret", "password", "authorization", "cookie",
            "card", "pan", "cvv", "email", "phone", "mobile", "address", "passport", "idnumber",
            "credential", "privatekey", "apikey", "accesskey"}) {
            if (normalizedKey.contains(token)) return true;
        }
        return false;
    }

    private static String redactText(String value) {
        String redacted = value;
        redacted = redacted.replaceAll("(?i)[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", "[REDACTED_EMAIL]");
        redacted = redacted.replaceAll("(?<!\\d)(?:\\d[ -]?){13,19}(?!\\d)", "[REDACTED_CARD]");
        redacted = redacted.replaceAll("(?<!\\d)(?:\\+?86[- ]?)?1[3-9]\\d{9}(?!\\d)", "[REDACTED_PHONE]");
        redacted = redacted.replaceAll("(?i)bearer\\s+[A-Za-z0-9._~+/=-]+", "Bearer [REDACTED]");
        redacted = redacted.replaceAll("(?i)(token|secret|password|authorization)\\s*[:=]\\s*\\S+", "$1=[REDACTED]");
        return redacted;
    }

    private Map<String, Object> parseDetails(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }
}
