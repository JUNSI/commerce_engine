package com.deepcommerce.apps.commerce.continuity;

import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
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
public class ContinuityService {

    private final ContinuityPendingRequestRepository repository;
    private final TraceService traceService;
    private final ObjectMapper objectMapper;

    public Map<String, Object> evaluate(String failureType, Map<String, Object> context) {
        if (TransactionScopeContext.get().map(com.deepcommerce.platform.ownership.TransactionScope::getTenantId)
            .map("group"::equalsIgnoreCase).orElse(false)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot evaluate commercial continuity decisions");
        }
        String type = failureType == null ? "NORMAL" : failureType.trim().toUpperCase();
        String decision;
        List<String> allowedActions = new ArrayList<>();
        boolean requiresPending = false;
        boolean inventoryPromise = false;
        String message;
        switch (type) {
            case "OUT_OF_STOCK", "STOCKOUT" -> {
                decision = "EXPLICIT_REJECTION";
                allowedActions = List.of("SAVE_BASKET", "SELECT_ALTERNATIVE", "CONTACT_ASSOCIATE");
                message = "Item is out of stock; no inventory reservation can be promised";
            }
            case "TIMEOUT" -> {
                decision = "TECHNICAL_TIMEOUT";
                allowedActions = List.of("SAVE_BASKET", "CREATE_PENDING_CONFIRMATION", "QUERY_ORIGINAL_REFERENCE");
                requiresPending = true;
                message = "Dependency timed out; preserve the basket and allow a pending request without stock promise";
            }
            case "UNAVAILABLE" -> {
                decision = "DEPENDENCY_UNAVAILABLE";
                allowedActions = List.of("SAVE_BASKET", "CONTACT_ASSOCIATE", "RETRY_LATER");
                requiresPending = true;
                message = "Dependency is unavailable; no operation was confirmed";
            }
            case "UNKNOWN" -> {
                decision = "UNKNOWN_OUTCOME";
                allowedActions = List.of("QUERY_ORIGINAL_REFERENCE", "SAVE_BASKET", "CREATE_PENDING_CONFIRMATION");
                requiresPending = true;
                message = "Outcome is unknown; query the original reference before retrying; do not repeat a charge";
            }
            case "AUTH_ERROR", "AUTHENTICATION_ERROR", "CONFIG_ERROR", "CONFIGURATION_ERROR" -> {
                decision = "AUTH_OR_CONFIG_ERROR";
                allowedActions = List.of("RE_AUTHENTICATE", "CONTACT_SUPPORT");
                message = "Authentication or configuration error; operator action required";
            }
            case "NORMAL", "SUCCESS", "OK" -> {
                decision = "ALLOW";
                allowedActions = List.of("CONTINUE_CHECKOUT");
                message = "No continuity exception detected";
            }
            default -> {
                decision = "UNKNOWN_FAILURE";
                allowedActions = List.of("SAVE_BASKET", "QUERY_ORIGINAL_REFERENCE", "CONTACT_ASSOCIATE");
                requiresPending = true;
                message = "Unclassified failure; do not assume success or failure";
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("failureType", type);
        result.put("decision", decision);
        result.put("allowedActions", allowedActions);
        result.put("requiresPendingConfirmation", requiresPending);
        result.put("inventoryPromise", inventoryPromise);
        result.put("message", message);
        result.put("evaluatedAt", LocalDateTime.now().toString());
        if (context != null) {
            result.put("context", context);
        }
        return result;
    }

    @Transactional
    public Map<String, Object> createPending(Map<String, Object> request) {
        TransactionScope scope = TransactionScopeContext.require();
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot create commercial continuity requests");
        }
        if (request == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Pending request body is required");
        }
        String idempotencyKey = text(request.get("idempotencyKey"));
        if (idempotencyKey != null) {
            var existing = repository.findByTenantIdAndIdempotencyKey(scope.getTenantId(), idempotencyKey);
            if (existing.isPresent()) {
                return toView(existing.get());
            }
        }
        String failureType = firstNonBlank(text(request.get("failureType")), "TIMEOUT");
        Map<String, Object> evaluation = evaluate(failureType, request);
        ContinuityPendingRequest entity = new ContinuityPendingRequest();
        entity.setRequestNo("PND-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase());
        entity.setTenantId(scope.getTenantId());
        entity.setMaisonId(scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId());
        entity.setQuoteNo(text(request.get("quoteNo")));
        entity.setOrderNo(text(request.get("orderNo")));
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
        ContinuityPendingRequest saved = repository.save(entity);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("requestNo", saved.getRequestNo());
        details.put("failureType", failureType);
        details.put("allowedActions", actions);
        details.put("quoteNo", saved.getQuoteNo());
        details.put("orderNo", saved.getOrderNo());
        String reference = firstNonBlank(saved.getOrderNo(), saved.getQuoteNo(), saved.getRequestNo());
        traceService.record(scope.getTenantId(), reference, "commerce-runtime", "Continuity", "continuity",
            "pending", firstNonBlank(text(request.get("message")), evaluation.get("message").toString()), details);
        return toView(saved);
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
        String normalized = status == null || status.isBlank() ? "RECOVERED" : status.trim().toUpperCase();
        if (!List.of("RECOVERED", "CANCELLED", "PENDING_CONFIRMATION").contains(normalized)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported pending request status: " + normalized);
        }
        entity.setStatus(normalized);
        ContinuityPendingRequest saved = repository.save(entity);
        traceService.record(tenantId, firstNonBlank(saved.getOrderNo(), saved.getQuoteNo(), saved.getRequestNo()),
            "commerce-runtime", "Continuity", "continuity", "RECOVERED".equals(normalized) ? "success" : "pending",
            "Pending request status updated to " + normalized, Map.of("requestNo", saved.getRequestNo(), "status", normalized));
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

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value;
        }
        return null;
    }
}
