package com.deepcommerce.apps.management.notification;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Signed provider delivery-receipt webhook (/callbacks/** exempt from ownership filter).
 * Verifies HMAC-SHA256 over timestamp + raw body before updating providerStatus/deliveredAt.
 */
@RestController
@RequestMapping("/callbacks/notifications")
@RequiredArgsConstructor
public class NotificationReceiptController {

    private final NotificationService notificationService;
    private final Environment environment;

    @Value("${ce.notification.webhook-secret-ref:${CE_NOTIFICATION_WEBHOOK_SECRET_REF:}}")
    private String webhookSecretRef;

    @Value("${ce.notification.webhook-tolerance-seconds:300}")
    private long toleranceSeconds;

    @PostMapping("/{provider}")
    public ResponseEntity<?> receipt(@PathVariable String provider,
                                     @RequestHeader(value = "X-Notification-Signature", required = false) String signature,
                                     @RequestHeader(value = "X-Notification-Timestamp", required = false) String timestamp,
                                     @RequestBody(required = false) String rawBody) {
        try {
            verify(signature, timestamp, rawBody);
            if (rawBody == null || rawBody.isBlank()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Receipt body is required");
            }
            Map<String, Object> body;
            try {
                body = new com.fasterxml.jackson.databind.ObjectMapper().readValue(rawBody, Map.class);
            } catch (Exception e) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Receipt body must be valid JSON");
            }
            String notificationNo = text(body, "notificationNo");
            String providerStatus = firstNonBlank(text(body, "providerStatus"), text(body, "status"));
            String detail = firstNonBlank(text(body, "detail"), text(body, "reason"));
            String eventId = firstNonBlank(text(body, "eventId"), timestamp);
            Map<String, Object> updated = notificationService.applyReceipt(
                notificationNo, provider, providerStatus, detail, eventId);
            Map<String, Object> out = new LinkedHashMap<>(updated);
            out.put("received", true);
            out.put("provider", provider);
            return ResponseEntity.ok(Result.ok(out, TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    private void verify(String signature, String timestamp, String rawBody) {
        String secret = resolveSecret(webhookSecretRef);
        if (secret == null || secret.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Notification webhook secret reference is not configured (fail-closed)");
        }
        if (signature == null || signature.isBlank() || timestamp == null || timestamp.isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Receipt signature and timestamp are required");
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp.trim());
            if (ts > 10_000_000_000L) ts = ts / 1000L;
        } catch (NumberFormatException e) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Invalid receipt timestamp");
        }
        if (Math.abs(Instant.now().getEpochSecond() - ts) > Math.max(toleranceSeconds, 1)) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Receipt timestamp is outside allowed window");
        }
        String provided = signature.trim();
        if (provided.toLowerCase(Locale.ROOT).startsWith("sha256=")) provided = provided.substring(7);
        String expected = hmacHex(secret, timestamp.trim() + "\n" + (rawBody == null ? "" : rawBody));
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
            provided.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8))) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Invalid notification receipt signature");
        }
    }

    private String resolveSecret(String ref) {
        if (ref == null || ref.isBlank()) return null;
        String trimmed = ref.trim();
        String name;
        if (trimmed.startsWith("env:")) {
            name = trimmed.substring(4).trim();
            if (name.isEmpty()) return null;
            String value = System.getenv(name);
            if (value == null || value.isBlank()) value = environment.getProperty(name);
            return value;
        }
        if (trimmed.startsWith("config:") || trimmed.startsWith("secret:")) {
            name = trimmed.substring(trimmed.indexOf(':') + 1).trim();
            return name.isEmpty() ? null : environment.getProperty(name);
        }
        return null;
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

    private static String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String s = String.valueOf(body.get(key)).trim();
        return s.isEmpty() ? null : s;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }
}
