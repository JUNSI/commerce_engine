package com.deepcommerce.apps.commerce.fulfillment;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Executes outbound side effects with a durable idempotency ledger. Successful responses are
 * replayed without a second external call when the same tenant/action/idempotency key repeats;
 * failures remain visible with attempt count and last error for retry/reconciliation.
 */
@Service
@RequiredArgsConstructor
public class ExternalActionLedgerService {

    private final ExternalActionLedgerRepository repository;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    private <T> T inNewTransaction(Supplier<T> action) {
        if (transactionManager == null) return action.get();
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template.execute(status -> action.get());
    }

    public Map<String, Object> execute(TransactionScope scope, String processNo, String orderNo,
                                       String actionType, String idempotencyKey, String requestHash,
                                       Supplier<Map<String, Object>> call) {
        if (scope == null || scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required for external action");
        }
        if (actionType == null || actionType.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "actionType is required");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "idempotencyKey is required");
        }
        String key = idempotencyKey.trim();
        String hash = requestHash == null || requestHash.isBlank()
            ? sha256(actionType + "|" + orderNo + "|" + key) : requestHash;
        ExternalActionLedger found = repository
            .findByTenantIdAndActionTypeAndIdempotencyKey(scope.getTenantId(), actionType, key)
            .orElse(null);
        if (found != null) {
            if (found.getRequestHash() != null && !found.getRequestHash().equals(hash)) {
                throw new DcException(DcErrorCode.CONFLICT,
                    "Idempotency key reused with different external action content: " + actionType);
            }
            if ("SUCCESS".equals(found.getStatus())) {
                Map<String, Object> replay = readJson(found.getLastResponseJson());
                replay.put("idempotentReplay", true);
                replay.put("ledgerAction", actionType);
                if (found.getExternalReference() != null) {
                    replay.putIfAbsent("externalReference", found.getExternalReference());
                }
                return replay;
            }
        }
        final ExternalActionLedger ledger;
        if (found != null) {
            ledger = found;
        } else {
            ExternalActionLedger created = new ExternalActionLedger();
            created.setTenantId(scope.getTenantId());
            created.setMaisonId(scope.getMaisonId());
            created.setProcessNo(processNo);
            created.setOrderNo(orderNo);
            created.setActionType(actionType);
            created.setIdempotencyKey(key);
            created.setRequestHash(hash);
            created.setStatus("PENDING");
            created.setAttempts(0);
            ledger = inNewTransaction(() -> repository.save(created));
        }
        ledger.setStatus("IN_PROGRESS");
        ledger.setAttempts((ledger.getAttempts() == null ? 0 : ledger.getAttempts()) + 1);
        inNewTransaction(() -> repository.save(ledger));
        try {
            Map<String, Object> result = call.get();
            Map<String, Object> normalized = result == null ? new LinkedHashMap<>() : new LinkedHashMap<>(result);
            String externalRef = extractReference(normalized);
            ledger.setStatus("SUCCESS");
            ledger.setLastError(null);
            ledger.setExternalReference(externalRef);
            ledger.setLastResponseJson(writeJson(normalized));
            inNewTransaction(() -> repository.save(ledger));
            normalized.put("ledgerAction", actionType);
            if (externalRef != null) normalized.putIfAbsent("externalReference", externalRef);
            return normalized;
        } catch (RuntimeException e) {
            ledger.setStatus("FAILED");
            ledger.setLastError(truncate(e.getMessage(), 500));
            inNewTransaction(() -> repository.save(ledger));
            if (e instanceof DcException dc) throw dc;
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "External action " + actionType + " failed: " + e.getClass().getSimpleName());
        }
    }

    public List<Map<String, Object>> listForOrder(TransactionScope scope, String orderNo) {
        List<ExternalActionLedger> rows = orderNo == null || orderNo.isBlank()
            ? repository.findAll()
            : repository.findByTenantIdAndOrderNoOrderByCreatedAtAsc(scope.getTenantId(), orderNo.trim());
        return rows.stream()
            .filter(r -> scope.getTenantId().equals(r.getTenantId()))
            .map(this::toView)
            .toList();
    }

    public List<Map<String, Object>> listForProcess(TransactionScope scope, String processNo) {
        List<ExternalActionLedger> rows = repository
            .findByTenantIdAndProcessNoOrderByCreatedAtAsc(scope.getTenantId(), processNo);
        return rows.stream().map(this::toView).toList();
    }

    private Map<String, Object> toView(ExternalActionLedger row) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", row.getId());
        view.put("processNo", row.getProcessNo());
        view.put("orderNo", row.getOrderNo());
        view.put("actionType", row.getActionType());
        view.put("idempotencyKey", row.getIdempotencyKey());
        view.put("externalReference", row.getExternalReference());
        view.put("status", row.getStatus());
        view.put("attempts", row.getAttempts());
        view.put("lastError", row.getLastError());
        view.put("response", readJson(row.getLastResponseJson()));
        view.put("createdAt", row.getCreatedAt());
        view.put("updatedAt", row.getUpdatedAt());
        return view;
    }

    private String extractReference(Map<String, Object> result) {
        for (String key : List.of("reservationNo", "omsOrderNo", "externalOrderReference",
            "omsReturnNo", "omsExchangeNo", "refundNo", "bookingNo", "fapiaoNo", "providerReference")) {
            Object value = result.get(key);
            if (value != null && !String.valueOf(value).isBlank()) {
                String s = String.valueOf(value);
                return s.length() > 128 ? s.substring(0, 128) : s;
            }
        }
        return null;
    }

    private Map<String, Object> readJson(String json) {
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        try {
            return new LinkedHashMap<>(objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {}));
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private String writeJson(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
