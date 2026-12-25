package com.deepcommerce.apps.integration.connector.lifecycle;

import com.deepcommerce.apps.integration.connector.IntegrationCallbackReceipt;
import com.deepcommerce.apps.integration.connector.IntegrationCallbackReceiptRepository;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Signed fapiao provider callback. HMAC-SHA256 over timestamp + newline + raw body with
 * replay protection (unique tenant+provider+eventId) and payload conflict detection.
 */
@RestController
@RequestMapping("/callbacks/fapiao")
@RequiredArgsConstructor
public class FapiaoCallbackController {

    private final FapiaoLifecycleService lifecycleService;
    private final IntegrationCallbackReceiptRepository receiptRepository;
    private final ObjectMapper objectMapper;

    @Value("${ce.integration.callback.verify.enabled:true}")
    private boolean verifyEnabled;

    @Value("${ce.integration.callback.secret:${CE_INTEGRATION_CALLBACK_SECRET:}}")
    private String callbackSecret;

    @Value("${ce.integration.callback.timestamp-window-seconds:300}")
    private long timestampWindowSeconds;

    @PostMapping("/{provider}")
    public ResponseEntity<?> receive(@PathVariable String provider,
                                     @RequestHeader(value = "X-Fapiao-Signature", required = false) String signature,
                                     @RequestHeader(value = "X-Fapiao-Timestamp", required = false) String timestamp,
                                     @RequestBody(required = false) String rawBody) {
        try {
            verify(signature, timestamp, rawBody);
            if (rawBody == null || rawBody.isBlank()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Fapiao callback body is required");
            }
            JsonNode root;
            try {
                root = objectMapper.readTree(rawBody);
            } catch (Exception e) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Fapiao callback body must be valid JSON");
            }
            String tenantId = text(root, "tenantId");
            String requestNo = text(root, "requestNo");
            String eventId = firstNonBlank(text(root, "eventId"), sha256(rawBody).substring(0, 32));
            String status = text(root, "status");
            String providerFapiaoNo = text(root, "fapiaoNo");
            if (tenantId == null || requestNo == null || status == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Fapiao callback requires tenantId, requestNo and status");
            }
            String normalizedProvider = provider == null || provider.isBlank()
                ? "default" : provider.trim().toLowerCase(Locale.ROOT);
            String payloadHash = sha256(rawBody);
            IntegrationCallbackReceipt receipt = receiptRepository
                .findByTenantIdAndProviderAndEventId(tenantId, "fapiao:" + normalizedProvider, eventId)
                .orElse(null);
            if (receipt != null) {
                if (!payloadHash.equals(receipt.getPayloadHash())) {
                    throw new DcException(DcErrorCode.CONFLICT, "Fapiao callback eventId reused with different payload");
                }
                if ("PROCESSED".equals(receipt.getStatus())) {
                    Map<String, Object> duplicate = new LinkedHashMap<>();
                    duplicate.put("received", true);
                    duplicate.put("duplicate", true);
                    duplicate.put("eventId", eventId);
                    duplicate.put("requestNo", requestNo);
                    duplicate.put("applied", false);
                    return ResponseEntity.ok(Result.ok(duplicate, TraceContext.getOrCreate()));
                }
            } else {
                receipt = new IntegrationCallbackReceipt();
                receipt.setTenantId(tenantId);
                receipt.setProvider("fapiao:" + normalizedProvider);
                receipt.setEventId(eventId);
                receipt.setOrderNo(requestNo);
                receipt.setExternalStatus(status.toUpperCase(Locale.ROOT));
                receipt.setPayloadHash(payloadHash);
                receipt.setSignatureValid(true);
                receipt.setStatus("RECEIVED");
                receipt.setAttempts(0);
                receipt = receiptRepository.save(receipt);
            }
            receipt.setAttempts((receipt.getAttempts() == null ? 0 : receipt.getAttempts()) + 1);
            Map<String, Object> result = lifecycleService.applyCallback(
                normalizedProvider, eventId, tenantId, requestNo, text(root, "orderNo"),
                status, providerFapiaoNo, payloadHash);
            receipt.setStatus("PROCESSED");
            receipt.setProcessedAt(LocalDateTime.now());
            receipt.setLastError(null);
            receipt.setResponseBody(truncate(String.valueOf(result), 4000));
            receiptRepository.save(receipt);
            result.put("received", true);
            result.put("eventId", eventId);
            result.put("provider", normalizedProvider);
            return ResponseEntity.ok(Result.ok(result, TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case CONFLICT -> HttpStatus.CONFLICT;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error("INTERNAL_ERROR", "Fapiao callback failed", TraceContext.getOrCreate()));
        }
    }

    private void verify(String signature, String timestamp, String rawBody) {
        if (!verifyEnabled) return;
        if (callbackSecret == null || callbackSecret.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Integration callback secret is not configured (fail-closed)");
        }
        if (signature == null || signature.isBlank() || timestamp == null || timestamp.isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Fapiao callback signature and timestamp are required");
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp.trim());
            if (ts > 10_000_000_000L) ts = ts / 1000L;
        } catch (NumberFormatException e) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Invalid Fapiao callback timestamp");
        }
        if (Math.abs(Instant.now().getEpochSecond() - ts) > Math.max(timestampWindowSeconds, 1)) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Fapiao callback timestamp is outside allowed window");
        }
        String provided = signature.trim();
        if (provided.toLowerCase(Locale.ROOT).startsWith("sha256=")) provided = provided.substring(7);
        String expected = hmacHex(callbackSecret, timestamp.trim() + "\n" + rawBody);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
            provided.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8))) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Invalid Fapiao callback signature");
        }
    }

    private static String hmacHex(String secret, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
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
        String v = node.path(field).asText();
        return v == null || v.isBlank() ? null : v.trim();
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
