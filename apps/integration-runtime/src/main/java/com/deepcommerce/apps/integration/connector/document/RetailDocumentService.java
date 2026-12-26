package com.deepcommerce.apps.integration.connector.document;

import com.deepcommerce.apps.integration.connector.IntegrationAuditBridge;
import com.deepcommerce.apps.integration.connector.IntegrationRequestContext;
import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.metrics.BusinessSloMetrics;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Active retail document / certificate lifecycle: issue, query, verify, download and
 * void. Documents are tenant/Maison scoped and content-hash bound; verification never
 * fabricates a document and voided documents report valid=false.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RetailDocumentService {

    private static final Set<String> ALLOWED_TYPES = Set.of(
        "CERTIFICATE", "AUTHENTICITY_CERTIFICATE", "RECEIPT", "INVOICE", "WARRANTY", "OTHER");

    private final RetailDocumentRepository repository;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private IntegrationAuditBridge auditBridge;

    @Autowired(required = false)
    private SiemAuditForwarder siemAuditForwarder;

    @Autowired(required = false)
    private BusinessSloMetrics businessSloMetrics;

    public Map<String, Object> issue(Map<String, Object> body) {
        TransactionScope scope = requireCommercialScope();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "document body is required");
        String orderNo = requireText(body.get("orderNo"), "orderNo");
        String documentType = requireText(body.get("documentType"), "documentType").toUpperCase(Locale.ROOT);
        if (!ALLOWED_TYPES.contains(documentType)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "documentType must be one of " + String.join(", ", ALLOWED_TYPES));
        }
        String title = firstNonBlank(text(body.get("title")), documentType + " " + orderNo);
        if (title.length() > 256) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "title exceeds 256 characters");
        }
        Object rawContent = body.get("content");
        if (rawContent == null) rawContent = body.get("contentJson");
        String contentJson = serializeContent(rawContent);
        if (contentJson != null && contentJson.length() > 16000) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "document content exceeds 16000 characters");
        }
        RetailDocument document = new RetailDocument();
        document.setDocumentNo("RDOC-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT));
        document.setTenantId(scope.getTenantId());
        document.setMaisonId(scope.getMaisonId());
        document.setDocumentType(documentType);
        document.setOrderNo(orderNo);
        document.setCustomerId(trimToNull(text(body.get("customerId"))));
        document.setStoreCode(trimToNull(text(body.get("storeCode"))));
        document.setTitle(title);
        document.setContentJson(contentJson);
        document.setContentHash(sha256(documentType + "|" + orderNo + "|" + title + "|" + String.valueOf(contentJson)));
        document.setVerifyCode("VC-" + UUID.randomUUID().toString().replace("-", "").substring(0, 24).toUpperCase(Locale.ROOT));
        document.setStatus("ISSUED");
        document.setDownloadCount(0);
        document.setIssuedAt(LocalDateTime.now());
        document.setCreatedBy(firstNonBlank(IntegrationRequestContext.getActor(), "system"));
        RetailDocument saved = repository.save(document);
        audit(scope, "RETAIL_DOCUMENT_ISSUE", saved.getDocumentNo(), "SUCCESS",
            "type=" + documentType + ";orderNo=" + orderNo);
        metric("success");
        return view(saved);
    }

    public List<Map<String, Object>> list(String orderNo, String customerId, String documentType) {
        TransactionScope scope = requireCommercialScope();
        List<RetailDocument> rows;
        if (orderNo != null && !orderNo.isBlank()) {
            rows = repository.findByTenantIdAndOrderNoOrderByCreatedAtDesc(scope.getTenantId(), orderNo.trim());
        } else if (customerId != null && !customerId.isBlank()) {
            rows = repository.findByTenantIdAndCustomerIdOrderByCreatedAtDesc(scope.getTenantId(), customerId.trim());
        } else {
            rows = repository.findByTenantIdOrderByCreatedAtDesc(scope.getTenantId());
        }
        String type = documentType == null || documentType.isBlank() ? null : documentType.trim().toUpperCase(Locale.ROOT);
        return rows.stream()
            .filter(r -> type == null || type.equals(r.getDocumentType()))
            .map(this::view)
            .toList();
    }

    public Map<String, Object> get(String documentNo) {
        TransactionScope scope = requireCommercialScope();
        return view(requireDocument(scope, documentNo));
    }

    public Map<String, Object> verify(String documentNo) {
        TransactionScope scope = requireCommercialScope();
        RetailDocument document = requireDocument(scope, documentNo);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("valid", "ISSUED".equals(document.getStatus()));
        out.put("documentNo", document.getDocumentNo());
        out.put("documentType", document.getDocumentType());
        out.put("orderNo", document.getOrderNo());
        out.put("status", document.getStatus());
        out.put("contentHash", document.getContentHash());
        out.put("issuedAt", document.getIssuedAt());
        out.put("voidedAt", document.getVoidedAt());
        out.put("voidReason", document.getVoidReason());
        audit(scope, "RETAIL_DOCUMENT_VERIFY", document.getDocumentNo(), "SUCCESS",
            "status=" + document.getStatus());
        return out;
    }

    public Map<String, Object> download(String documentNo) {
        TransactionScope scope = requireCommercialScope();
        RetailDocument document = requireDocument(scope, documentNo);
        if (!List.of("ISSUED", "VOIDED").contains(document.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Document is not downloadable in status " + document.getStatus());
        }
        document.setDownloadCount((document.getDownloadCount() == null ? 0 : document.getDownloadCount()) + 1);
        RetailDocument saved = repository.save(document);
        String actor = firstNonBlank(IntegrationRequestContext.getActor(), "unknown");
        Map<String, Object> out = view(saved);
        out.put("downloadAvailable", true);
        out.put("downloadDescriptor", "retail-document://" + saved.getDocumentNo());
        out.put("watermark", "CE-" + scope.getTenantId() + "-" + actor + "-" + System.currentTimeMillis());
        out.put("content", readContent(saved.getContentJson()));
        audit(scope, "RETAIL_DOCUMENT_DOWNLOAD", saved.getDocumentNo(), "SUCCESS", "actor=" + actor);
        metric("success");
        return out;
    }

    public Map<String, Object> voidDocument(String documentNo, String reason) {
        TransactionScope scope = requireCommercialScope();
        RetailDocument document = requireDocument(scope, documentNo);
        if ("VOIDED".equals(document.getStatus())) {
            return view(document);
        }
        if (!"ISSUED".equals(document.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only ISSUED document can be voided; current status " + document.getStatus());
        }
        document.setStatus("VOIDED");
        document.setVoidedAt(LocalDateTime.now());
        document.setVoidReason(truncate(firstNonBlank(reason, "VOIDED_BY_OPERATOR"), 500));
        RetailDocument saved = repository.save(document);
        audit(scope, "RETAIL_DOCUMENT_VOID", saved.getDocumentNo(), "SUCCESS",
            "reason=" + saved.getVoidReason());
        metric("success");
        return view(saved);
    }

    private RetailDocument requireDocument(TransactionScope scope, String documentNo) {
        if (documentNo == null || documentNo.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "documentNo is required");
        }
        RetailDocument document = repository.findByDocumentNo(documentNo.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Retail document not found: " + documentNo));
        if (!scope.getTenantId().equals(document.getTenantId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Retail document not found: " + documentNo);
        }
        if (scope.getMaisonId() != null && document.getMaisonId() != null
            && !scope.getMaisonId().equals(document.getMaisonId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Retail document not found: " + documentNo);
        }
        return document;
    }

    private Map<String, Object> view(RetailDocument d) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", d.getId());
        v.put("documentNo", d.getDocumentNo());
        v.put("tenantId", d.getTenantId());
        v.put("maisonId", d.getMaisonId());
        v.put("documentType", d.getDocumentType());
        v.put("orderNo", d.getOrderNo());
        v.put("customerId", d.getCustomerId());
        v.put("storeCode", d.getStoreCode());
        v.put("title", d.getTitle());
        v.put("contentHash", d.getContentHash());
        v.put("verifyCode", d.getVerifyCode());
        v.put("status", d.getStatus());
        v.put("downloadCount", d.getDownloadCount());
        v.put("issuedAt", d.getIssuedAt());
        v.put("voidedAt", d.getVoidedAt());
        v.put("voidReason", d.getVoidReason());
        v.put("createdBy", d.getCreatedBy());
        v.put("createdAt", d.getCreatedAt());
        v.put("updatedAt", d.getUpdatedAt());
        v.put("readOnly", false);
        return v;
    }

    private Object readContent(String json) {
        if (json == null || json.isBlank()) return null;
        try { return objectMapper.readValue(json, Object.class); }
        catch (Exception e) { return json; }
    }

    private String serializeContent(Object raw) {
        if (raw == null) return null;
        if (raw instanceof String s) return s.isBlank() ? null : s;
        try { return objectMapper.writeValueAsString(raw); }
        catch (Exception e) { throw new DcException(DcErrorCode.INVALID_REQUEST, "document content is not serializable"); }
    }

    private TransactionScope requireCommercialScope() {
        TransactionScope scope = TransactionScopeContext.require();
        if (scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot manage retail documents");
        }
        return scope;
    }

    private void audit(TransactionScope scope, String action, String objectId, String outcome, String detail) {
        String traceId = TraceContext.getTraceId().orElse(null);
        try {
            if (auditBridge != null) {
                auditBridge.record(scope.getTenantId(), IntegrationRequestContext.getWorkspaceId(),
                    IntegrationRequestContext.getActor(), action, "RETAIL_DOCUMENT", objectId, outcome, traceId, null, detail);
            }
            if (siemAuditForwarder != null) {
                siemAuditForwarder.emit(scope.getTenantId(), "integration-runtime", action, "RETAIL_DOCUMENT",
                    objectId, outcome, detail, traceId);
            }
        } catch (Exception ignored) {
            // audit failure must not hide document result
        }
    }

    private void metric(String outcome) {
        if (businessSloMetrics != null) {
            businessSloMetrics.event("documents", "success".equals(outcome) ? "success" : "failure");
        }
    }

    private static String requireText(Object raw, String field) {
        String value = text(raw);
        if (value == null) throw new DcException(DcErrorCode.INVALID_REQUEST, field + " is required");
        return value;
    }

    private static String text(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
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

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
