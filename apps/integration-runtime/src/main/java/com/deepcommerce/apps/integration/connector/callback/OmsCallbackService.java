package com.deepcommerce.apps.integration.connector.callback;

import com.deepcommerce.apps.integration.connector.IntegrationCallbackReceipt;
import com.deepcommerce.apps.integration.connector.IntegrationCallbackReceiptRepository;
import com.deepcommerce.apps.integration.connector.IntegrationAuditBridge;
import com.deepcommerce.apps.integration.connector.IntegrationRequestContext;
import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Verifies, deduplicates and forwards inbound OMS callbacks. Signature verification uses
 * shared callback secret (HMAC-SHA256 over timestamp + newline + raw body) with a bounded
 * timestamp window. Replay of a processed event returns duplicate=true without forwarding.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OmsCallbackService {

    private final IntegrationCallbackReceiptRepository receiptRepository;
    private final CommerceCallbackClient commerceCallbackClient;
    private final ObjectMapper objectMapper;

    @Value("${ce.integration.callback.verify.enabled:true}")
    private boolean verifyEnabled;

    @Value("${ce.integration.callback.secret:${CE_INTEGRATION_CALLBACK_SECRET:}}")
    private String callbackSecret;

    @Value("${ce.integration.callback.timestamp-window-seconds:300}")
    private long timestampWindowSeconds;

    @Autowired(required = false)
    private IntegrationAuditBridge auditBridge;

    @Autowired(required = false)
    private SiemAuditForwarder siemAuditForwarder;

    public Map<String, Object> handle(String provider, String rawBody, String signature,
                                      String timestamp, Map<String, String> scopeHeaders) {
        String normalizedProvider = provider == null || provider.isBlank() ? "default" : provider.trim().toLowerCase();
        if (rawBody == null || rawBody.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Callback body is required");
        }
        verifySignature(signature, timestamp, rawBody, scopeHeaders);
        JsonNode root;
        try {
            root = objectMapper.readTree(rawBody);
        } catch (Exception e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Callback body must be valid JSON");
        }
        JsonNode data = root.has("data") && root.get("data").isObject() ? root.get("data") : root;
        String tenantId = text(data, "tenantId");
        if (tenantId == null) tenantId = header(scopeHeaders, "X-CE-Tenant-Id");
        if (tenantId == null) tenantId = header(scopeHeaders, "tenant_id");
        if (tenantId == null) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Callback tenantId is required");
        }
        String orderNo = firstNonBlank(text(data, "orderNo"), text(data, "externalOrderNumber"));
        String eventId = firstNonBlank(text(data, "eventId"),
            header(scopeHeaders, "X-CE-Event-Id"), sha256(rawBody).substring(0, 32));
        String externalStatus = firstNonBlank(text(data, "status"), text(data, "orderStatus"));
        if (externalStatus == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Callback status is required");
        }
        if (orderNo == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Callback orderNo is required");
        }
        String payloadHash = sha256(rawBody);
        String maisonId = firstNonBlank(text(data, "maisonId"), header(scopeHeaders, "X-CE-Maison-Id"));
        String marketId = firstNonBlank(text(data, "marketId"), header(scopeHeaders, "X-CE-Market-Id"));
        String sellingEntityId = firstNonBlank(text(data, "sellingEntityId"), header(scopeHeaders, "X-CE-Selling-Entity-Id"));

        IntegrationCallbackReceipt receipt = receiptRepository
            .findByTenantIdAndProviderAndEventId(tenantId, normalizedProvider, eventId)
            .orElse(null);
        if (receipt != null) {
            if (!payloadHash.equals(receipt.getPayloadHash())) {
                throw new DcException(DcErrorCode.CONFLICT,
                    "Callback eventId reused with different payload");
            }
            if ("PROCESSED".equals(receipt.getStatus())) {
                Map<String, Object> duplicate = new LinkedHashMap<>();
                duplicate.put("received", true);
                duplicate.put("duplicate", true);
                duplicate.put("eventId", eventId);
                duplicate.put("provider", normalizedProvider);
                duplicate.put("orderNo", orderNo);
                duplicate.put("status", receipt.getStatus());
                duplicate.put("processedAt", receipt.getProcessedAt());
                return duplicate;
            }
        } else {
            receipt = new IntegrationCallbackReceipt();
            receipt.setTenantId(tenantId);
            receipt.setMaisonId(maisonId);
            receipt.setProvider(normalizedProvider);
            receipt.setEventId(eventId);
            receipt.setOrderNo(orderNo);
            receipt.setExternalStatus(externalStatus.toUpperCase());
            receipt.setPayloadHash(payloadHash);
            receipt.setSignatureValid(true);
            receipt.setStatus("RECEIVED");
            receipt.setAttempts(0);
            receipt = receiptRepository.save(receipt);
        }

        receipt.setAttempts(receipt.getAttempts() == null ? 1 : receipt.getAttempts() + 1);
        try {
            Map<String, Object> forwarded = commerceCallbackClient.forwardOmsCallback(
                normalizedProvider, eventId, tenantId, maisonId, marketId, sellingEntityId, rawBody);
            receipt.setStatus("PROCESSED");
            receipt.setProcessedAt(LocalDateTime.now());
            receipt.setLastError(null);
            receipt.setResponseBody(truncate(String.valueOf(forwarded), 4000));
            receiptRepository.save(receipt);
            audit(tenantId, normalizedProvider, "OMS_CALLBACK", eventId, true, "status=" + externalStatus);
            Map<String, Object> result = new LinkedHashMap<>(forwarded);
            result.put("received", true);
            result.put("duplicate", false);
            result.put("eventId", eventId);
            result.put("provider", normalizedProvider);
            result.put("orderNo", orderNo);
            result.put("callbackStatus", externalStatus.toUpperCase());
            return result;
        } catch (RuntimeException e) {
            receipt.setStatus("FAILED");
            receipt.setLastError(truncate(e.getMessage(), 500));
            receiptRepository.save(receipt);
            audit(tenantId, normalizedProvider, "OMS_CALLBACK", eventId, false, e.getMessage());
            if (e instanceof DcException dc) throw dc;
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OMS callback forward failed: " + e.getClass().getSimpleName());
        }
    }

    public Map<String, Object> receipts(int page, int size, String status) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        var pageable = org.springframework.data.domain.PageRequest.of(safePage, safeSize);
        var result = status == null || status.isBlank()
            ? receiptRepository.findAll(pageable)
            : receiptRepository.findByTenantIdAndStatusOrderByReceivedAtDesc("", status.trim().toUpperCase(), pageable);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", result.getContent());
        out.put("total", result.getTotalElements());
        out.put("page", safePage);
        out.put("size", safeSize);
        return out;
    }

    private void verifySignature(String signature, String timestamp, String rawBody, Map<String, String> headers) {
        if (!verifyEnabled) return;
        if (callbackSecret == null || callbackSecret.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Integration callback secret is not configured (fail-closed)");
        }
        if (timestamp == null || timestamp.isBlank() || signature == null || signature.isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED,
                "OMS callback signature and timestamp are required");
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp.trim());
            if (ts > 10_000_000_000L) ts = ts / 1000L;
        } catch (NumberFormatException e) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Invalid callback timestamp");
        }
        long now = Instant.now().getEpochSecond();
        if (Math.abs(now - ts) > Math.max(timestampWindowSeconds, 1)) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Callback timestamp is outside allowed window");
        }
        String provided = signature.trim();
        if (provided.startsWith("sha256=")) provided = provided.substring(7);
        String expected = hmacHex(callbackSecret, timestamp.trim() + "\n" + rawBody);
        if (!MessageDigest.isEqual(provided.toLowerCase().getBytes(StandardCharsets.UTF_8),
            expected.getBytes(StandardCharsets.UTF_8))) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Invalid OMS callback signature");
        }
    }

    private void audit(String tenantId, String provider, String action, String eventId, boolean success, String detail) {
        try {
            if (auditBridge != null) {
                auditBridge.record(tenantId, IntegrationRequestContext.getWorkspaceId(),
                    IntegrationRequestContext.getActor(), action, "OMS_CALLBACK:" + provider, provider,
                    success ? "SUCCESS" : "FAIL", TraceContext.getTraceId().orElse(null), null, detail);
            }
            if (siemAuditForwarder != null) {
                siemAuditForwarder.emit(tenantId, "integration-runtime", action, "OMS_CALLBACK:" + provider,
                    eventId, success ? "SUCCESS" : "FAILURE", detail, TraceContext.getTraceId().orElse(null));
            }
        } catch (Exception ignored) {
            // audit failure must not hide callback outcome
        }
    }

    private static String hmacHex(String secret, String value) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC unavailable", e);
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

    private static String text(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) return null;
        String value = node.path(field).asText();
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String header(Map<String, String> headers, String name) {
        if (headers == null) return null;
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)) {
                String v = e.getValue();
                return v == null || v.isBlank() ? null : v.trim();
            }
        }
        return null;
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
