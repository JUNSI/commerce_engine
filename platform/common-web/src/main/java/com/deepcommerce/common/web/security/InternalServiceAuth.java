package com.deepcommerce.common.web.security;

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
 * Shared helper for service-to-service zero-trust headers. When signing is enabled,
 * internal calls must carry service identity, scope, timestamp and an HMAC-SHA256
 * signature bound to method/path/body. Secrets are resolved from non-secret references
 * by callers and never logged.
 */
public final class InternalServiceAuth {

    public static final String HEADER_SERVICE = "X-CE-Service-Id";
    public static final String HEADER_SCOPE = "X-CE-Scope";
    public static final String HEADER_TIMESTAMP = "X-CE-Timestamp";
    public static final String HEADER_SIGNATURE = "X-CE-Signature";

    private InternalServiceAuth() {}

    public static Map<String, String> sign(String secret, String serviceId, String scope,
                                           String method, String path, String body, Instant timestamp) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("Internal service signing secret is not configured");
        }
        long ts = timestamp == null ? Instant.now().getEpochSecond() : timestamp.getEpochSecond();
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(HEADER_SERVICE, serviceId);
        headers.put(HEADER_SCOPE, scope);
        headers.put(HEADER_TIMESTAMP, String.valueOf(ts));
        headers.put(HEADER_SIGNATURE, signature(secret, serviceId, scope, method, path, body, ts));
        return headers;
    }

    public static boolean verify(String secret, long toleranceSeconds, String serviceId, String scope,
                                 String method, String path, String body, String timestamp, String provided) {
        if (secret == null || secret.isBlank() || serviceId == null || serviceId.isBlank()
                || scope == null || scope.isBlank() || timestamp == null || provided == null) {
            return false;
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp.trim());
            if (ts > 10_000_000_000L) ts = ts / 1000L;
        } catch (NumberFormatException e) {
            return false;
        }
        if (Math.abs(Instant.now().getEpochSecond() - ts) > Math.max(toleranceSeconds, 1)) {
            return false;
        }
        String expected = signature(secret, serviceId, scope, method, path, body, ts);
        String actual = provided.trim();
        if (actual.startsWith("sha256=")) actual = actual.substring("sha256=".length());
        return MessageDigest.isEqual(expected.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8),
                actual.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }

    public static boolean scopeAllowed(String grantedExpression, String required) {
        if (grantedExpression == null || grantedExpression.isBlank()) return false;
        if (required == null || required.isBlank()) return true;
        for (String scope : grantedExpression.split("[ ,]+")) {
            String normalized = scope.trim();
            if (normalized.equals(required) || normalized.equals("*") || normalized.startsWith(required + ":")) {
                return true;
            }
        }
        return false;
    }

    private static String signature(String secret, String serviceId, String scope, String method,
                                    String path, String body, long timestamp) {
        String canonical = serviceId.trim() + "\n" + scope.trim() + "\n"
            + (method == null ? "" : method.trim().toUpperCase(Locale.ROOT)) + "\n"
            + (path == null ? "" : path.trim()) + "\n" + timestamp + "\n" + sha256(body);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }

    private static String sha256(String body) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((body == null ? "" : body).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
