package com.deepcommerce.apps.commerce.continuity;

import com.deepcommerce.apps.commerce.quote.RuntimePolicyService;
import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Policy-driven continuity decisions (P0-25). Each decision is derived deterministically
 * from the verified, pinned signed policy snapshot and the operation/failure inputs; no
 * built-in fallback policy is used. Explicit rejects and auth/config errors cannot be
 * bypassed through pending confirmation or fault fallback.
 */
@Service
@RequiredArgsConstructor
public class ContinuityService {

    private final ContinuityPendingRequestRepository repository;
    private final TraceService traceService;
    private final ObjectMapper objectMapper;
    private final RuntimePolicyService runtimePolicyService;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    private <T> T inTransaction(java.util.function.Supplier<T> action) {
        if (transactionManager == null) {
            return action.get();
        }
        return new TransactionTemplate(transactionManager).execute(status -> action.get());
    }

    public Map<String, Object> evaluate(String failureType, Map<String, Object> context) {
        TransactionScope scope = TransactionScopeContext.require();
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot evaluate commercial continuity decisions");
        }
        RuntimePolicyService.Snapshot snapshot = runtimePolicyService.requireActiveSnapshot(scope);
        JsonNode continuity;
        try {
            JsonNode content = objectMapper.readTree(snapshot.contentJson());
            continuity = content.path("continuity");
        } catch (Exception e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Published policy content is not valid JSON");
        }
        if (!continuity.isObject()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Published policy release has no continuity rules: " + snapshot.releaseNo());
        }
        String type = failureType == null || failureType.isBlank() ? "NORMAL"
            : failureType.trim().toUpperCase(Locale.ROOT);
        String decision = text(continuity.path("decisions"), type);
        if (decision == null) {
            decision = "UNKNOWN_FAILURE";
        }
        if (!continuity.path("decisions").has(type)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Continuity policy does not define failure type: " + type);
        }
        List<String> allowedActions = new ArrayList<>();
        JsonNode actionsNode = continuity.path("allowedActions").path(type);
        if (actionsNode.isArray()) {
            for (JsonNode node : actionsNode) {
                if (node != null && !node.asText("").isBlank()) allowedActions.add(node.asText());
            }
        }
        if (allowedActions.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Continuity policy has no allowed actions for failure type: " + type);
        }
        boolean requiresPending = continuity.path("pendingConfirmation").path(type).asBoolean(false);
        boolean inventoryPromise = continuity.path("inventoryPromise").asBoolean(false);
        boolean hardDeny = containsText(continuity.path("policyHardDenies"), type);
        boolean auditedReject = containsText(continuity.path("auditedRejects"), type);
        // Fail-safe guards that policy cannot relax.
        if (hardDeny || auditedReject) {
            requiresPending = false;
            inventoryPromise = false;
        }
        if ("OUT_OF_STOCK".equals(type) || "STOCKOUT".equals(type)) {
            inventoryPromise = false;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        String limitReason = null;
        if (requiresPending) {
            JsonNode limits = continuity.path("limits");
            String operation = firstNonBlank(text(context, "operation"), "CONTINUITY");
            String channel = firstNonBlank(text(context, "channel"), "web").toLowerCase(Locale.ROOT);
            BigDecimal amount = decimal(context == null ? null : context.get("amount"));
            BigDecimal maxPendingAmount = limits.hasNonNull("maxPendingAmount")
                ? limits.path("maxPendingAmount").decimalValue() : null;
            List<String> allowedOperations = textList(limits.path("allowedOperations"));
            List<String> allowedChannels = textList(limits.path("allowedChannels"));
            if (!allowedOperations.isEmpty() && !allowedOperations.stream().anyMatch(o -> o.equalsIgnoreCase(operation))) {
                limitReason = "Operation " + operation + " is not allowed for pending confirmation by policy";
            } else if (!allowedChannels.isEmpty() && !allowedChannels.stream().anyMatch(c -> c.equalsIgnoreCase(channel))) {
                limitReason = "Channel " + channel + " is not allowed for pending confirmation by policy";
            } else if (maxPendingAmount != null && amount != null && amount.compareTo(maxPendingAmount) > 0) {
                limitReason = "Amount " + amount + " exceeds pending confirmation limit " + maxPendingAmount;
            }
        }
        if (limitReason != null) {
            decision = "DENY_LIMIT_EXCEEDED";
            requiresPending = false;
            allowedActions = List.of("SAVE_BASKET", "CONTACT_ASSOCIATE");
            inventoryPromise = false;
        }

        String message = messageFor(type, decision);
        if (limitReason != null) message = limitReason;
        String nextAction = text(continuity.path("nextAction"), type);
        if (nextAction == null && !allowedActions.isEmpty()) nextAction = allowedActions.get(0);

        String decisionMode = decision.equals("ALLOW") ? "ALLOW"
            : decision.equals("DENY_LIMIT_EXCEEDED") || decision.startsWith("EXPLICIT")
                || decision.equals("AUTH_OR_CONFIG_ERROR") ? "DENY"
            : requiresPending ? "PENDING" : "ALLOW_WITH_LIMIT";

        result.put("failureType", type);
        result.put("decision", decision);
        result.put("decisionMode", decisionMode);
        result.put("allowedActions", allowedActions);
        result.put("nextAction", nextAction);
        result.put("requiresPendingConfirmation", requiresPending);
        result.put("inventoryPromise", inventoryPromise);
        result.put("message", message);
        result.put("evaluatedAt", LocalDateTime.now().toString());
        result.put("policyReleaseId", snapshot.releaseNo());
        result.put("policyVersion", snapshot.contentHash());
        result.put("policySource", snapshot.source());
        result.put("policyExpiresAt", snapshot.expiresAt() == null ? null : snapshot.expiresAt().toString());
        result.put("decisionInputHash", inputHash(snapshot.releaseNo(), type, context));
        if (context != null) {
            result.put("context", redactContext(context));
        }
        return result;
    }

    public Map<String, Object> createPending(Map<String, Object> request) {
        TransactionScope scope = TransactionScopeContext.require();
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot create commercial continuity requests");
        }
        if (request == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Pending request body is required");
        }
        String idempotencyKey = text(request, "idempotencyKey");
        if (idempotencyKey != null) {
            var existing = repository.findByTenantIdAndIdempotencyKey(scope.getTenantId(), idempotencyKey);
            if (existing.isPresent()) {
                return toView(existing.get());
            }
        }
        String failureType = firstNonBlank(text(request, "failureType"), "TIMEOUT");
        Map<String, Object> evaluation = evaluate(failureType, request);
        if (!Boolean.TRUE.equals(evaluation.get("requiresPendingConfirmation"))) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Failure type " + failureType.toUpperCase(Locale.ROOT)
                    + " cannot be converted into pending confirmation: " + evaluation.get("decision"));
        }
        ContinuityPendingRequest entity = new ContinuityPendingRequest();
        entity.setRequestNo("PND-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase());
        entity.setTenantId(scope.getTenantId());
        entity.setMaisonId(scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId());
        entity.setQuoteNo(text(request, "quoteNo"));
        entity.setOrderNo(text(request, "orderNo"));
        entity.setFailureType(failureType);
        entity.setStatus("PENDING_CONFIRMATION");
        entity.setIdempotencyKey(idempotencyKey);
        try {
            entity.setDecisionJson(objectMapper.writeValueAsString(evaluation));
            entity.setInputJson(objectMapper.writeValueAsString(request));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize pending request", e);
        }
        @SuppressWarnings("unchecked")
        List<String> actions = (List<String>) evaluation.get("allowedActions");
        entity.setAllowedActions(String.join(",", actions));
        return inTransaction(() -> {
            ContinuityPendingRequest saved = repository.save(entity);

            Map<String, Object> details = new LinkedHashMap<>();
            details.put("requestNo", saved.getRequestNo());
            details.put("failureType", failureType);
            details.put("allowedActions", actions);
            details.put("quoteNo", saved.getQuoteNo());
            details.put("orderNo", saved.getOrderNo());
            details.put("policyReleaseId", evaluation.get("policyReleaseId"));
            details.put("policyVersion", evaluation.get("policyVersion"));
            details.put("policySource", evaluation.get("policySource"));
            details.put("decisionInputHash", evaluation.get("decisionInputHash"));
            String reference = firstNonBlank(saved.getOrderNo(), saved.getQuoteNo(), saved.getRequestNo());
            traceService.record(scope.getTenantId(), reference, "commerce-runtime", "Continuity", "continuity",
                "pending", firstNonBlank(text(request, "message"), String.valueOf(evaluation.get("message"))), details);
            return toView(saved);
        });
    }

    @Transactional(readOnly = true)
    public Map<String, Object> get(String tenantId, String requestNo) {
        requireNonGroup(tenantId);
        ContinuityPendingRequest entity = repository.findByTenantIdAndRequestNo(tenantId, requestNo)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Pending request not found: " + requestNo));
        return toView(entity);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String tenantId) {
        requireNonGroup(tenantId);
        return repository.findByTenantIdOrderByCreatedAtDesc(tenantId).stream().map(this::toView).toList();
    }

    @Transactional
    public Map<String, Object> resolve(String tenantId, String requestNo, String status) {
        requireNonGroup(tenantId);
        ContinuityPendingRequest entity = repository.findByTenantIdAndRequestNo(tenantId, requestNo)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Pending request not found: " + requestNo));
        String normalized = status == null || status.isBlank() ? "RECOVERED" : status.trim().toUpperCase(Locale.ROOT);
        if (!List.of("RECOVERED", "CANCELLED", "PENDING_CONFIRMATION").contains(normalized)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported pending request status: " + normalized);
        }
        entity.setStatus(normalized);
        ContinuityPendingRequest saved = repository.save(entity);
        Map<String, Object> resolveDetails = new LinkedHashMap<>();
        resolveDetails.put("requestNo", saved.getRequestNo());
        resolveDetails.put("status", normalized);
        if (saved.getOrderNo() != null) resolveDetails.put("orderNo", saved.getOrderNo());
        if (saved.getQuoteNo() != null) resolveDetails.put("quoteNo", saved.getQuoteNo());
        resolveDetails.put("allowedActions", List.of());
        traceService.record(tenantId, firstNonBlank(saved.getOrderNo(), saved.getQuoteNo(), saved.getRequestNo()),
            "commerce-runtime", "Continuity", "continuity", "RECOVERED".equals(normalized) ? "success" : "pending",
            "Pending request status updated to " + normalized, resolveDetails);
        return toView(saved);
    }

    private void requireNonGroup(String tenantId) {
        if ("group".equalsIgnoreCase(tenantId)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot access commercial continuity requests");
        }
    }

    private Map<String, Object> toView(ContinuityPendingRequest entity) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", entity.getId());
        view.put("requestNo", entity.getRequestNo());
        view.put("tenantId", entity.getTenantId());
        view.put("maisonId", entity.getMaisonId());
        view.put("quoteNo", entity.getQuoteNo());
        view.put("orderNo", entity.getOrderNo());
        view.put("failureType", entity.getFailureType());
        view.put("status", entity.getStatus());
        view.put("allowedActions", entity.getAllowedActions() == null ? List.of()
            : List.of(entity.getAllowedActions().split(",")));
        view.put("idempotencyKey", entity.getIdempotencyKey());
        try {
            view.put("decision", entity.getDecisionJson() == null ? Map.of()
                : objectMapper.readValue(entity.getDecisionJson(), Map.class));
            view.put("input", entity.getInputJson() == null ? Map.of()
                : objectMapper.readValue(entity.getInputJson(), Map.class));
        } catch (Exception ignored) {
            view.put("decision", Map.of());
            view.put("input", Map.of());
        }
        view.put("createdAt", entity.getCreatedAt());
        view.put("updatedAt", entity.getUpdatedAt());
        return view;
    }

    private static String messageFor(String type, String decision) {
        return switch (type) {
            case "OUT_OF_STOCK", "STOCKOUT" -> "Item is out of stock; no inventory reservation can be promised";
            case "TIMEOUT" -> "Dependency timed out; preserve the basket and allow a pending request without stock promise";
            case "UNAVAILABLE" -> "Dependency is unavailable; no operation was confirmed";
            case "UNKNOWN" -> "Outcome is unknown; query the original reference before retrying; do not repeat a charge";
            case "AUTH_ERROR", "AUTHENTICATION_ERROR", "CONFIG_ERROR", "CONFIGURATION_ERROR" ->
                "Authentication or configuration error; operator action required";
            case "NORMAL", "SUCCESS", "OK" -> "No continuity exception detected";
            default -> "Unclassified failure; do not assume success or failure";
        };
    }

    private static boolean containsText(JsonNode array, String value) {
        if (array == null || !array.isArray()) return false;
        for (JsonNode item : array) {
            if (item != null && value.equalsIgnoreCase(item.asText())) return true;
        }
        return false;
    }

    private static List<String> textList(JsonNode array) {
        List<String> values = new ArrayList<>();
        if (array != null && array.isArray()) {
            for (JsonNode item : array) {
                if (item != null && !item.asText("").isBlank()) values.add(item.asText());
            }
        }
        return values;
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) return null;
        String value = node.path(field).asText();
        return value == null || value.isBlank() ? null : value;
    }

    private static String text(Map<String, Object> map, String key) {
        if (map == null || map.get(key) == null) return null;
        String value = String.valueOf(map.get(key)).trim();
        return value.isEmpty() ? null : value;
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) return null;
        if (value instanceof BigDecimal bd) return bd;
        if (value instanceof Number n) return new BigDecimal(n.toString());
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String inputHash(String releaseNo, String type, Map<String, Object> context) {
        Map<String, Object> canonical = new TreeMap<>();
        canonical.put("policyReleaseId", releaseNo);
        canonical.put("failureType", type);
        if (context != null) {
            for (String key : List.of("operation", "channel", "amount", "currency", "quoteNo", "orderNo",
                "customerTier", "sku", "quantity")) {
                if (context.get(key) != null) canonical.put(key, context.get(key));
            }
        }
        try {
            byte[] bytes = objectMapper.writeValueAsBytes(canonical);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException("Cannot compute continuity decision hash", e);
        }
    }

    private Map<String, Object> redactContext(Map<String, Object> context) {
        Map<String, Object> redacted = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : context.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().toLowerCase(Locale.ROOT);
            if (key.contains("token") || key.contains("secret") || key.contains("password")
                || key.contains("card") || key.contains("email") || key.contains("phone")
                || key.contains("address") || key.contains("authorization")) {
                redacted.put(entry.getKey(), "[REDACTED]");
            } else {
                redacted.put(entry.getKey(), entry.getValue());
            }
        }
        return redacted;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value;
        }
        return null;
    }
}
