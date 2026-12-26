package com.deepcommerce.apps.commerce.trace;

import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TraceService {

    private static final Map<String, String> REFERENCE_KEYS = Map.ofEntries(
        Map.entry("orderno", "orderNo"),
        Map.entry("quoteno", "quoteNo"),
        Map.entry("paymentno", "paymentNo"),
        Map.entry("intentno", "intentNo"),
        Map.entry("cartid", "cartNo"),
        Map.entry("cartno", "cartNo"),
        Map.entry("checkoutcartid", "checkoutCartNo"),
        Map.entry("checkoutcartno", "checkoutCartNo"),
        Map.entry("requestno", "requestNo"),
        Map.entry("refundno", "refundNo"),
        Map.entry("rmano", "rmaNo"),
        Map.entry("returnno", "returnNo"),
        Map.entry("commandid", "commandId"),
        Map.entry("attemptno", "attemptNo"),
        Map.entry("providerreference", "providerReference"),
        Map.entry("statementref", "statementRef")
    );

    private final TraceEventRepository repository;
    private final TraceEventReferenceRepository referenceRepository;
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
        Map<String, Object> safeDetails = details == null ? Map.of() : sanitizeDetails(details);
        try {
            event.setDetailsJson(details == null ? "{}" : objectMapper.writeValueAsString(safeDetails));
        } catch (Exception e) {
            event.setDetailsJson("{}");
        }
        event.setOccurredAt(LocalDateTime.now());
        TraceEvent saved = repository.save(event);
        saveReferenceLinks(tenantId, saved, referenceId, safeDetails);
        return saved;
    }

    private void saveReferenceLinks(String tenantId, TraceEvent event, String explicitReference,
                                    Map<String, Object> details) {
        if (event == null || event.getId() == null) return;
        Map<String, String> refs = extractReferences(explicitReference, details);
        if (refs.isEmpty()) return;
        List<TraceEventReference> links = new ArrayList<>();
        Set<String> seenValues = new LinkedHashSet<>();
        for (Map.Entry<String, String> entry : refs.entrySet()) {
            String value = entry.getValue();
            if (!seenValues.add(value)) continue;
            TraceEventReference link = new TraceEventReference();
            link.setTenantId(tenantId);
            link.setEventId(event.getId());
            link.setReferenceType(entry.getKey());
            link.setReferenceId(value);
            links.add(link);
        }
        referenceRepository.saveAll(links);
    }

    private Map<String, String> extractReferences(String explicitReference, Map<String, Object> details) {
        Map<String, String> refs = new LinkedHashMap<>();
        putReference(refs, "reference", explicitReference);
        if (details != null) {
            for (Map.Entry<String, Object> entry : details.entrySet()) {
                String normalized = entry.getKey() == null ? ""
                    : entry.getKey().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
                String type = REFERENCE_KEYS.get(normalized);
                if (type == null || entry.getValue() == null) continue;
                String value = String.valueOf(entry.getValue());
                putReference(refs, type, value);
            }
        }
        return refs;
    }

    private void putReference(Map<String, String> refs, String type, String raw) {
        if (raw == null) return;
        String value = raw.trim();
        if (value.isEmpty() || "unknown".equalsIgnoreCase(value) || value.contains("[REDACTED")) return;
        if (value.length() > 128) value = value.substring(0, 128);
        refs.putIfAbsent(type, value);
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
            String ref = reference.trim();
            Map<Long, TraceEvent> merged = new LinkedHashMap<>();
            // 1. Canonical reference links (exact, indexed).
            List<TraceEventReference> links = referenceRepository.findByTenantIdAndReferenceId(tenantId, ref);
            if (links != null && !links.isEmpty()) {
                List<Long> ids = links.stream().map(TraceEventReference::getEventId)
                    .filter(java.util.Objects::nonNull).distinct().toList();
                if (!ids.isEmpty()) {
                    for (TraceEvent event : repository.findAllById(ids)) {
                        if (tenantId.equals(event.getTenantId())) merged.put(event.getId(), event);
                    }
                }
            }
            // 2. Legacy direct reference / trace id columns.
            for (TraceEvent event : repository.findByTenantIdAndReferenceIdOrderByOccurredAtAsc(tenantId, ref)) {
                merged.put(event.getId(), event);
            }
            for (TraceEvent event : repository.findByTenantIdAndTraceIdOrderByOccurredAtAsc(tenantId, ref)) {
                merged.put(event.getId(), event);
            }
            // 3. Legacy rows created before reference links existed: exact JSON string token only.
            String quotedRef = jsonQuoted(ref);
            for (TraceEvent event : repository.findByTenantIdAndDetailsJsonContainingOrderByOccurredAtAsc(tenantId, ref)) {
                String detailsJson = event.getDetailsJson();
                if (detailsJson != null && quotedRef != null && detailsJson.contains(quotedRef)) {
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
        String latestStatus = null;
        String latestStage = null;
        String latestTraceId = TraceContext.getTraceId().orElse(null);
        List<String> latestAllowedActions = List.of();
        Map<String, Object> allDetails = new LinkedHashMap<>();
        String outcomeMessage = "No trace events found for reference";

        for (TraceEvent event : events) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", event.getEventKey());
            view.put("traceId", event.getTraceId());
            view.put("referenceId", event.getReferenceId());
            view.put("source", event.getSource());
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
            latestStatus = event.getStatus() == null ? null : event.getStatus().trim().toLowerCase(Locale.ROOT);
            latestStage = event.getStageKey();
            latestTraceId = event.getTraceId() != null ? event.getTraceId() : latestTraceId;
            if (details.get("orderNo") != null) orderNo = String.valueOf(details.get("orderNo"));
            if (details.get("quoteNo") != null) quoteNo = String.valueOf(details.get("quoteNo"));
            if (details.get("paymentNo") != null) paymentNo = String.valueOf(details.get("paymentNo"));
            if (details.get("intentNo") != null) intentNo = String.valueOf(details.get("intentNo"));
            if (details.get("totalAmount") != null) totalAmount = details.get("totalAmount");
            if (details.get("allowedActions") instanceof List<?> list) {
                latestAllowedActions = list.stream().map(String::valueOf).toList();
            } else {
                latestAllowedActions = List.of();
            }
            outcomeMessage = event.getMessage() != null && !event.getMessage().isBlank()
                ? event.getMessage() : outcomeMessage;
        }

        String outcomeType;
        List<String> allowedActions = List.of();
        if (events.isEmpty()) {
            // No recorded events is absence of evidence, not an in-flight transaction.
            outcomeType = "unknown";
        } else {
            switch (latestStatus == null ? "" : latestStatus) {
                case "failure", "failed", "rejected", "declined", "risk_unavailable" -> outcomeType = "failure";
                case "timeout" -> outcomeType = "timeout";
                case "unknown" -> outcomeType = "paymentUnknown";
                case "pending", "pending_review", "processing" -> {
                    outcomeType = "payment".equalsIgnoreCase(latestStage) ? "paymentUnknown" : "pendingConfirmation";
                    if ("order".equalsIgnoreCase(latestStage) || "pending_review".equals(latestStatus)) {
                        outcomeType = "pending";
                    }
                }
                case "success", "completed", "ok" -> outcomeType = "success";
                default -> outcomeType = "unknown";
            }
            if ("pendingConfirmation".equals(outcomeType) || "paymentUnknown".equals(outcomeType)
                    || "pending".equals(outcomeType)) {
                allowedActions = latestAllowedActions;
                if (allowedActions.isEmpty() && "continuity".equalsIgnoreCase(latestStage)) {
                    allowedActions = List.of("SAVE_BASKET", "QUERY_ORIGINAL_REFERENCE", "CREATE_PENDING_CONFIRMATION");
                }
            }
        }
        outcome.put("type", outcomeType);
        outcome.put("message", outcomeMessage);
        outcome.put("allowedActions", allowedActions);
        outcome.put("orderNo", orderNo);
        outcome.put("quoteNo", quoteNo);
        outcome.put("paymentNo", paymentNo);
        outcome.put("intentNo", intentNo);
        outcome.put("traceId", latestTraceId);
        outcome.put("found", !events.isEmpty());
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
        result.put("traceId", latestTraceId);
        result.put("found", !events.isEmpty());
        result.put("events", eventViews);
        result.put("outcome", outcome);
        result.put("details", allDetails);
        return result;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> recentEvents(String tenantId, int limit) {
        if ("group".equalsIgnoreCase(tenantId)) {
            throw new com.deepcommerce.platform.error.DcException(
                com.deepcommerce.platform.error.DcErrorCode.FORBIDDEN,
                "Group workspace cannot read commercial transaction traces");
        }
        int safeLimit = Math.min(Math.max(limit, 1), 500);
        List<TraceEvent> events = repository.findByTenantIdOrderByOccurredAtDesc(tenantId, PageRequest.of(0, safeLimit)).getContent();
        List<Map<String, Object>> result = new ArrayList<>();
        for (TraceEvent event : events) {
            Map<String, Object> details = parseDetails(event.getDetailsJson());
            String transactionId = firstText(details.get("quoteNo"), details.get("orderNo"),
                details.get("intentNo"), details.get("paymentNo"), details.get("requestNo"),
                event.getReferenceId(), event.getTraceId(), event.getEventKey());
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", event.getEventKey());
            view.put("traceId", event.getTraceId());
            view.put("transactionId", transactionId);
            view.put("referenceId", event.getReferenceId());
            view.put("source", event.getSource());
            view.put("stage", event.getStage());
            view.put("stageKey", event.getStageKey());
            view.put("status", event.getStatus());
            view.put("message", event.getMessage());
            view.put("timestamp", event.getOccurredAt() == null ? "" : event.getOccurredAt().toString());
            result.add(view);
        }
        return result;
    }

    private static String firstText(Object... values) {
        for (Object value : values) {
            if (value == null) continue;
            String text = String.valueOf(value).trim();
            if (!text.isEmpty() && !"unknown".equalsIgnoreCase(text)) return text;
        }
        return "unknown";
    }

    private String jsonQuoted(String value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "\"" + value + "\"";
        }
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
