package com.deepcommerce.apps.integration.connector.lifecycle;

import com.deepcommerce.apps.integration.connector.IntegrationAuditBridge;
import com.deepcommerce.apps.integration.connector.IntegrationRequestContext;
import com.deepcommerce.apps.integration.connector.spoke.SpokeHttpTransport;
import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.metrics.BusinessSloMetrics;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * B-04 fapiao lifecycle: apply -> provider issue (ISSUED only on provider success) ->
 * signed callback / query -> red-flush -> reissue -> audited download. Provider failures
 * and timeouts never mark ISSUED and can be retried with the same idempotency key.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FapiaoLifecycleService {

    private static final List<String> ACTIVE_STATUSES = List.of("APPLIED", "ISSUED", "REISSUED");

    private final FapiaoRequestRepository repository;
    private final SpokeHttpTransport transport;
    private final Environment environment;

    @Autowired(required = false)
    private IntegrationAuditBridge auditBridge;

    @Autowired(required = false)
    private SiemAuditForwarder siemAuditForwarder;

    @Autowired(required = false)
    private BusinessSloMetrics businessSloMetrics;

    public Map<String, Object> apply(Map<String, Object> body, String idempotencyKey) {
        TransactionScope scope = requireCommercialScope();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "fapiao request body is required");
        String orderNo = requireText(body.get("orderNo"), "orderNo");
        String title = requireText(body.get("title"), "title");
        BigDecimal amount = decimal(body.get("amount"));
        String currency = text(body.get("currency"), "CNY").toUpperCase(Locale.ROOT);
        String taxNo = text(body.get("taxNo"), null);
        String email = text(body.get("email"), null);
        repository.findFirstByTenantIdAndOrderNoAndStatusInOrderByCreatedAtDesc(
                scope.getTenantId(), orderNo, ACTIVE_STATUSES)
            .ifPresent(existing -> {
                throw new DcException(DcErrorCode.CONFLICT,
                    "Active fapiao already exists for order " + orderNo + ": " + existing.getRequestNo()
                        + " (" + existing.getStatus() + ")");
            });
        String key = idempotencyKey == null || idempotencyKey.isBlank()
            ? "fapiao:apply:" + orderNo + ":" + UUID.randomUUID().toString().substring(0, 8)
            : idempotencyKey.trim();
        FapiaoRequest request = new FapiaoRequest();
        request.setRequestNo("FPREQ-" + UUID.randomUUID().toString().replace("-", "").substring(0, 18).toUpperCase(Locale.ROOT));
        request.setTenantId(scope.getTenantId());
        request.setMaisonId(scope.getMaisonId());
        request.setOrderNo(orderNo);
        request.setStatus("APPLIED");
        request.setTitle(title);
        request.setTaxNoMasked(maskTaxNo(taxNo));
        request.setAmount(amount);
        request.setCurrency(currency);
        request.setIdempotencyKey(key);
        request.setContentHash(sha256(orderNo + "|" + amount + "|" + currency + "|" + title + "|" + String.valueOf(taxNo) + "|" + String.valueOf(email)));
        request = repository.save(request);
        return issueWithProvider(scope, request, null);
    }

    public Map<String, Object> retry(String requestNo) {
        TransactionScope scope = requireCommercialScope();
        FapiaoRequest request = requireRequest(scope, requestNo);
        if (!List.of("APPLIED", "ISSUE_FAILED").contains(request.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Fapiao request cannot be retried from status " + request.getStatus());
        }
        return issueWithProvider(scope, request, null);
    }

    private Map<String, Object> issueWithProvider(TransactionScope scope, FapiaoRequest request, String reissueFrom) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("requestNo", request.getRequestNo());
        payload.put("orderNo", request.getOrderNo());
        payload.put("title", request.getTitle());
        payload.put("amount", request.getAmount());
        payload.put("currency", request.getCurrency());
        payload.put("tenantId", scope.getTenantId());
        if (scope.getMaisonId() != null) payload.put("maisonId", scope.getMaisonId());
        if (reissueFrom != null) payload.put("reissueFrom", reissueFrom);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-CE-Tenant-Id", scope.getTenantId());
        if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
        try {
            Map<String, Object> response = transport.call("fapiao", "POST", "/issue", payload, headers,
                request.getIdempotencyKey());
            String providerStatus = text(response.get("status"), "").toUpperCase(Locale.ROOT);
            if (!"ISSUED".equals(providerStatus)) {
                request.setStatus("ISSUE_FAILED");
                request.setLastError("Provider returned non-ISSUED status: " + providerStatus);
                repository.save(request);
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Fapiao provider did not confirm ISSUED (status=" + providerStatus + ")");
            }
            request.setStatus(reissueFrom == null ? "ISSUED" : "REISSUED");
            request.setProvider("fapiao");
            request.setProviderFapiaoNo(firstNonBlank(string(response.get("fapiaoNo")),
                string(response.get("providerReference")), request.getProviderFapiaoNo()));
            request.setProviderReference(firstNonBlank(string(response.get("providerReference")),
                string(response.get("serialNo")), request.getProviderReference()));
            if (reissueFrom != null) request.setOriginalFapiaoNo(reissueFrom);
            request.setIssuedAt(LocalDateTime.now());
            request.setLastError(null);
            FapiaoRequest saved = repository.save(request);
            audit(scope, reissueFrom == null ? "FAPIAO_ISSUE" : "FAPIAO_REISSUE", saved.getRequestNo(), "SUCCESS",
                "providerFapiaoNo=" + saved.getProviderFapiaoNo());
            return view(saved);
        } catch (DcException e) {
            if (!"ISSUE_FAILED".equals(request.getStatus())) {
                request.setStatus("ISSUE_FAILED");
                request.setLastError(truncate(e.getMessage(), 500));
                repository.save(request);
            }
            audit(scope, "FAPIAO_ISSUE", request.getRequestNo(), "FAILURE", e.getMessage());
            throw e;
        }
    }

    public Map<String, Object> redFlush(String requestNo, Map<String, Object> body) {
        TransactionScope scope = requireCommercialScope();
        FapiaoRequest request = requireRequest(scope, requestNo);
        if (!List.of("ISSUED", "REISSUED").contains(request.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only ISSUED/REISSUED fapiao can be red-flushed; current status " + request.getStatus());
        }
        com.deepcommerce.common.web.security.HighRiskApprovalClient.requireApproved(
            environment, "INVOICE_RED_FLUSH", "FAPIAO", request.getRequestNo(), request.getAmount());
        String reason = body == null ? null : text(body.get("reason"), null);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("requestNo", request.getRequestNo());
        payload.put("orderNo", request.getOrderNo());
        payload.put("fapiaoNo", request.getProviderFapiaoNo());
        payload.put("reason", reason == null ? "CUSTOMER_REQUEST" : reason);
        payload.put("tenantId", scope.getTenantId());
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-CE-Tenant-Id", scope.getTenantId());
        try {
            Map<String, Object> response = transport.call("fapiao", "POST", "/red-flush", payload, headers,
                "fapiao:red-flush:" + request.getRequestNo());
            String status = text(response.get("status"), "").toUpperCase(Locale.ROOT);
            if (!"RED_FLUSHED".equals(status) && !"SUCCESS".equals(status)) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Fapiao provider did not confirm red flush (status=" + status + ")");
            }
            request.setStatus("RED_FLUSHED");
            request.setRedFlushedAt(LocalDateTime.now());
            request.setProviderReference(firstNonBlank(string(response.get("redFlushNo")), request.getProviderReference()));
            request.setLastError(null);
            FapiaoRequest saved = repository.save(request);
            audit(scope, "FAPIAO_RED_FLUSH", saved.getRequestNo(), "SUCCESS", "reason=" + reason);
            return view(saved);
        } catch (DcException e) {
            request.setLastError(truncate(e.getMessage(), 500));
            repository.save(request);
            audit(scope, "FAPIAO_RED_FLUSH", request.getRequestNo(), "FAILURE", e.getMessage());
            throw e;
        }
    }

    public Map<String, Object> reissue(String requestNo) {
        TransactionScope scope = requireCommercialScope();
        FapiaoRequest request = requireRequest(scope, requestNo);
        if (!"RED_FLUSHED".equals(request.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only RED_FLUSHED fapiao can be reissued; current status " + request.getStatus());
        }
        request.setIdempotencyKey(request.getRequestNo() + ":reissue");
        request = repository.save(request);
        return issueWithProvider(scope, request, request.getProviderFapiaoNo());
    }

    public Map<String, Object> download(String requestNo) {
        TransactionScope scope = requireCommercialScope();
        FapiaoRequest request = requireRequest(scope, requestNo);
        if (!List.of("ISSUED", "REISSUED", "RED_FLUSHED").contains(request.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Fapiao is not issued; cannot download in status " + request.getStatus());
        }
        request.setDownloadCount((request.getDownloadCount() == null ? 0 : request.getDownloadCount()) + 1);
        FapiaoRequest saved = repository.save(request);
        String actor = firstNonBlank(IntegrationRequestContext.getActor(), "unknown");
        Map<String, Object> out = view(saved);
        out.put("downloadAvailable", true);
        out.put("downloadDescriptor", "fapiao://" + saved.getProvider() + "/" + saved.getProviderFapiaoNo());
        out.put("watermark", "CE-" + scope.getTenantId() + "-" + actor + "-" + System.currentTimeMillis());
        out.put("pdfUrl", "/api/v1/integrations/fapiao/requests/" + saved.getRequestNo() + "/content");
        audit(scope, "FAPIAO_DOWNLOAD", saved.getRequestNo(), "SUCCESS", "actor=" + actor);
        return out;
    }

    public List<Map<String, Object>> list(String orderNo) {
        TransactionScope scope = requireCommercialScope();
        List<FapiaoRequest> rows = orderNo == null || orderNo.isBlank()
            ? repository.findByTenantIdOrderByCreatedAtDesc(scope.getTenantId())
            : repository.findByTenantIdAndOrderNoOrderByCreatedAtDesc(scope.getTenantId(), orderNo.trim());
        return rows.stream().map(this::view).toList();
    }

    public Map<String, Object> get(String requestNo) {
        TransactionScope scope = requireCommercialScope();
        return view(requireRequest(scope, requestNo));
    }

    public Map<String, Object> applyCallback(String provider, String eventId, String tenantId,
                                             String requestNo, String orderNo, String status,
                                             String providerFapiaoNo, String payloadHash) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Fapiao callback tenantId is required");
        }
        if (requestNo == null || requestNo.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Fapiao callback requestNo is required");
        }
        FapiaoRequest request = repository.findByRequestNo(requestNo.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Fapiao request not found: " + requestNo));
        if (!tenantId.equals(request.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Fapiao callback tenant mismatch");
        }
        String normalized = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if (!List.of("ISSUED", "FAILED", "RED_FLUSHED").contains(normalized)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported fapiao callback status: " + status);
        }
        if (List.of("ISSUED", "REISSUED").contains(request.getStatus()) && List.of("ISSUED", "FAILED").contains(normalized)) {
            Map<String, Object> out = view(request);
            out.put("duplicate", true);
            out.put("applied", false);
            return out;
        }
        if ("ISSUED".equals(normalized)) {
            request.setStatus("ISSUED");
            request.setProviderFapiaoNo(firstNonBlank(providerFapiaoNo, request.getProviderFapiaoNo()));
            request.setIssuedAt(LocalDateTime.now());
            request.setLastError(null);
        } else if ("FAILED".equals(normalized)) {
            request.setStatus("ISSUE_FAILED");
            request.setLastError("Provider callback reported FAILED");
        } else if ("RED_FLUSHED".equals(normalized)) {
            request.setStatus("RED_FLUSHED");
            request.setRedFlushedAt(LocalDateTime.now());
        }
        FapiaoRequest saved = repository.save(request);
        audit(TransactionScope.builder().tenantId(saved.getTenantId()).maisonId(saved.getMaisonId()).build(),
            "FAPIAO_CALLBACK", saved.getRequestNo(), "SUCCESS", "provider=" + provider + ";status=" + normalized);
        Map<String, Object> out = view(saved);
        out.put("duplicate", false);
        out.put("applied", true);
        out.put("callbackStatus", normalized);
        return out;
    }

    private FapiaoRequest requireRequest(TransactionScope scope, String requestNo) {
        if (requestNo == null || requestNo.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "requestNo is required");
        }
        FapiaoRequest request = repository.findByRequestNo(requestNo.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Fapiao request not found: " + requestNo));
        if (!scope.getTenantId().equals(request.getTenantId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Fapiao request not found: " + requestNo);
        }
        if (scope.getMaisonId() != null && request.getMaisonId() != null
            && !scope.getMaisonId().equals(request.getMaisonId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Fapiao request not found: " + requestNo);
        }
        return request;
    }

    private Map<String, Object> view(FapiaoRequest r) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", r.getId());
        v.put("requestNo", r.getRequestNo());
        v.put("tenantId", r.getTenantId());
        v.put("maisonId", r.getMaisonId());
        v.put("orderNo", r.getOrderNo());
        v.put("status", r.getStatus());
        v.put("title", r.getTitle());
        v.put("taxNoMasked", r.getTaxNoMasked());
        v.put("amount", r.getAmount());
        v.put("currency", r.getCurrency());
        v.put("provider", r.getProvider());
        v.put("providerFapiaoNo", r.getProviderFapiaoNo());
        v.put("providerReference", r.getProviderReference());
        v.put("originalFapiaoNo", r.getOriginalFapiaoNo());
        v.put("contentHash", r.getContentHash());
        v.put("idempotencyKey", r.getIdempotencyKey());
        v.put("lastError", r.getLastError());
        v.put("downloadCount", r.getDownloadCount());
        v.put("createdAt", r.getCreatedAt());
        v.put("updatedAt", r.getUpdatedAt());
        v.put("issuedAt", r.getIssuedAt());
        v.put("redFlushedAt", r.getRedFlushedAt());
        return v;
    }

    private TransactionScope requireCommercialScope() {
        TransactionScope scope = TransactionScopeContext.require();
        if (scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot manage fapiao");
        }
        return scope;
    }

    private void audit(TransactionScope scope, String action, String objectId, String outcome, String detail) {
        if (businessSloMetrics != null) {
            businessSloMetrics.event("fapiao", "SUCCESS".equals(outcome) ? "success" : "failure");
        }
        String traceId = TraceContext.getTraceId().orElse(null);
        try {
            if (auditBridge != null) {
                auditBridge.record(scope.getTenantId(), IntegrationRequestContext.getWorkspaceId(),
                    IntegrationRequestContext.getActor(), action, "FAPIAO", objectId, outcome, traceId, null, detail);
            }
            if (siemAuditForwarder != null) {
                siemAuditForwarder.emit(scope.getTenantId(), "integration-runtime", action, "FAPIAO",
                    objectId, outcome, detail, traceId);
            }
        } catch (Exception ignored) {
            // audit failure must not hide lifecycle outcome
        }
    }

    private static String maskTaxNo(String taxNo) {
        if (taxNo == null || taxNo.isBlank()) return null;
        String t = taxNo.trim();
        if (t.length() <= 4) return "****";
        return t.substring(0, 2) + "******" + t.substring(t.length() - 2);
    }

    public static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static BigDecimal decimal(Object raw) {
        if (raw == null) return null;
        if (raw instanceof Number n) return new BigDecimal(n.toString());
        try {
            String s = String.valueOf(raw).trim();
            return s.isEmpty() ? null : new BigDecimal(s);
        } catch (NumberFormatException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "amount must be numeric");
        }
    }

    private static String requireText(Object raw, String field) {
        String value = trimToNull(raw == null ? null : String.valueOf(raw));
        if (value == null) throw new DcException(DcErrorCode.INVALID_REQUEST, field + " is required");
        return value;
    }

    private static String text(Object raw, String fallback) {
        String value = trimToNull(raw == null ? null : String.valueOf(raw));
        return value == null ? fallback : value;
    }

    private static String string(Object raw) {
        return trimToNull(raw == null ? null : String.valueOf(raw));
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String s = value.trim();
        return s.isEmpty() ? null : s;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
