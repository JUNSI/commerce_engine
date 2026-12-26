package com.deepcommerce.common.web.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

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
    public static final String HEADER_NONCE = "X-CE-Nonce";

    private static final Map<String, Long> SEEN_NONCES = new ConcurrentHashMap<>();
    private static final int MAX_NONCE_LENGTH = 128;

    private InternalServiceAuth() {}

    public static Map<String, String> sign(String secret, String serviceId, String scope,
                                           String method, String path, String body, Instant timestamp) {
        return signWithNonce(secret, serviceId, scope, method, path, body, timestamp, null);
    }

    /**
     * Signs a request with an optional nonce for replay protection. When nonce is present the
     * canonical signature includes it and the verifier records/consumes it within the tolerance window.
     */
    public static Map<String, String> signWithNonce(String secret, String serviceId, String scope,
                                                    String method, String path, String body,
                                                    Instant timestamp, String nonce) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("Internal service signing secret is not configured");
        }
        long ts = timestamp == null ? Instant.now().getEpochSecond() : timestamp.getEpochSecond();
        String effectiveNonce = nonce == null || nonce.isBlank() ? null : nonce.trim();
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(HEADER_SERVICE, serviceId);
        headers.put(HEADER_SCOPE, scope);
        headers.put(HEADER_TIMESTAMP, String.valueOf(ts));
        if (effectiveNonce != null) headers.put(HEADER_NONCE, effectiveNonce);
        headers.put(HEADER_SIGNATURE, signature(secret, serviceId, scope, method, path, body, ts, effectiveNonce));
        return headers;
    }

    /** Returns a fresh random nonce suitable for service-to-service signed calls. */
    public static String newNonce() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    public static boolean verify(String secret, long toleranceSeconds, String serviceId, String scope,
                                 String method, String path, String body, String timestamp, String provided) {
        return verifyWithNonce(secret, toleranceSeconds, serviceId, scope, method, path, body,
            timestamp, null, provided);
    }

    /**
     * Verifies signature + timestamp + optional nonce. When nonce is provided it is validated and
     * atomically consumed; reusing the same serviceId+nonce within the tolerance window is rejected.
     */
    public static boolean verifyWithNonce(String secret, long toleranceSeconds, String serviceId, String scope,
                                          String method, String path, String body, String timestamp,
                                          String nonce, String provided) {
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
        long now = Instant.now().getEpochSecond();
        if (Math.abs(now - ts) > Math.max(toleranceSeconds, 1)) {
            return false;
        }
        String effectiveNonce = nonce == null || nonce.isBlank() ? null : nonce.trim();
        if (effectiveNonce != null && effectiveNonce.length() > MAX_NONCE_LENGTH) {
            return false;
        }
        String expected = signature(secret, serviceId, scope, method, path, body, ts, effectiveNonce);
        String actual = provided.trim();
        if (actual.startsWith("sha256=")) actual = actual.substring("sha256=".length());
        boolean match = MessageDigest.isEqual(expected.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8),
                actual.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
        if (!match) return false;
        return effectiveNonce == null || consumeNonce(serviceId.trim(), effectiveNonce, ts, toleranceSeconds);
    }

    /** Verifies a signature against multiple active secrets (supports zero-downtime key rotation). */
    public static boolean verifyWithAnyKey(List<String> secrets, long toleranceSeconds, String serviceId,
                                           String scope, String method, String path, String body,
                                           String timestamp, String nonce, String provided) {
        if (secrets == null || secrets.isEmpty()) return false;
        for (String secret : secrets) {
            if (secret == null || secret.isBlank()) continue;
            if (verifyWithNonce(secret, toleranceSeconds, serviceId, scope, method, path, body,
                    timestamp, nonce, provided)) {
                return true;
            }
        }
        return false;
    }

    private static boolean consumeNonce(String serviceId, String nonce, long timestamp, long toleranceSeconds) {
        long now = Instant.now().getEpochSecond();
        long window = Math.max(toleranceSeconds, 1) * 2;
        SEEN_NONCES.entrySet().removeIf(e -> e.getValue() < now);
        String key = serviceId + ":" + nonce;
        long expires = timestamp + window;
        Long existing = SEEN_NONCES.putIfAbsent(key, expires);
        return existing == null || existing < now;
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
                                    String path, String body, long timestamp, String nonce) {
        String canonical = serviceId.trim() + "\n" + scope.trim() + "\n"
            + (method == null ? "" : method.trim().toUpperCase(Locale.ROOT)) + "\n"
            + (path == null ? "" : path.trim()) + "\n" + timestamp + "\n" + sha256(body)
            + (nonce == null || nonce.isBlank() ? "" : "\n" + nonce.trim());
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
