package com.deepcommerce.common.web.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * C-03 short-lived workload identity tokens (HS256 JWT-style) for service-to-service and
 * asynchronous event identity. Enforces audience, scope, expiry and single-use jti replay
 * protection, with multi-secret verification for zero-downtime rotation.
 */
public final class WorkloadIdentity {

    private static final Map<String, Long> SEEN_JTIS = new ConcurrentHashMap<>();
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();

    private WorkloadIdentity() {}

    public static String issue(String secret, String issuer, String caller, String audience,
                               String scope, long ttlSeconds) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 16) {
            throw new IllegalArgumentException("Workload identity secret must be configured");
        }
        long now = Instant.now().getEpochSecond();
        long exp = now + Math.max(ttlSeconds, 5);
        String header = B64.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = B64.encodeToString(("{\"iss\":\"" + esc(issuer) + "\",\"sub\":\"" + esc(caller)
            + "\",\"aud\":\"" + esc(audience) + "\",\"scope\":\"" + esc(scope)
            + "\",\"iat\":" + now + ",\"exp\":" + exp + ",\"jti\":\"" + UUID.randomUUID().toString().replace("-", "")
            + "\"}").getBytes(StandardCharsets.UTF_8));
        String signingInput = header + "." + payload;
        return signingInput + "." + B64.encodeToString(hmac(secret, signingInput));
    }

    public static VerifiedWorkload verify(List<String> secrets, String token, String expectedAudience,
                                          String requiredScope, long toleranceSeconds) {
        if (token == null || token.isBlank() || secrets == null || secrets.isEmpty()) {
            throw new WorkloadIdentityException("Invalid workload token");
        }
        String[] parts = token.trim().split("\\.");
        if (parts.length != 3) throw new WorkloadIdentityException("Workload token is malformed");
        String signingInput = parts[0] + "." + parts[1];
        byte[] provided;
        try { provided = B64D.decode(parts[2]); }
        catch (Exception e) { throw new WorkloadIdentityException("Workload token signature is malformed"); }
        boolean signatureValid = false;
        for (String secret : secrets) {
            if (secret == null || secret.isBlank()) continue;
            if (MessageDigest.isEqual(hmac(secret, signingInput), provided)) {
                signatureValid = true;
                break;
            }
        }
        if (!signatureValid) throw new WorkloadIdentityException("Workload token signature invalid");
        String json;
        try { json = new String(B64D.decode(parts[1]), StandardCharsets.UTF_8); }
        catch (Exception e) { throw new WorkloadIdentityException("Workload token payload is malformed"); }
        Map<String, String> claims = simpleClaims(json);
        String aud = claims.getOrDefault("aud", "");
        if (expectedAudience != null && !expectedAudience.isBlank() && !aud.equals(expectedAudience)) {
            throw new WorkloadIdentityException("Workload token audience mismatch");
        }
        long now = Instant.now().getEpochSecond();
        long exp = parseLong(claims.get("exp"));
        long iat = parseLong(claims.get("iat"));
        if (exp <= now || iat > now + Math.max(toleranceSeconds, 1)) {
            throw new WorkloadIdentityException("Workload token expired or not yet valid");
        }
        String scope = claims.getOrDefault("scope", "");
        if (requiredScope != null && !requiredScope.isBlank() && !InternalServiceAuth.scopeAllowed(scope, requiredScope)) {
            throw new WorkloadIdentityException("Workload token scope insufficient: " + requiredScope);
        }
        String jti = claims.getOrDefault("jti", "");
        if (jti.isBlank()) throw new WorkloadIdentityException("Workload token jti missing");
        SEEN_JTIS.entrySet().removeIf(e -> e.getValue() < now);
        Long existing = SEEN_JTIS.putIfAbsent(jti, exp + Math.max(toleranceSeconds, 1));
        if (existing != null && existing >= now) {
            throw new WorkloadIdentityException("Workload token replay detected");
        }
        return new VerifiedWorkload(claims.getOrDefault("sub", ""), claims.getOrDefault("iss", ""),
            aud, scope, exp, jti);
    }

    /** Async message identity: sign event id + payload hash with caller binding. */
    public static Map<String, String> signAsyncMessage(String secret, String caller, String eventId,
                                                       String eventType, String payload) {
        String token = issue(secret, "ce-event-bus", caller, "event-bus", "events:publish events:consume", 120);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-CE-Workload-Token", token);
        headers.put("X-CE-Event-Id", eventId == null ? "" : eventId);
        headers.put("X-CE-Event-Type", eventType == null ? "" : eventType);
        headers.put("X-CE-Event-Signature", hex(hmac(secret, (eventId == null ? "" : eventId) + "\n"
            + (eventType == null ? "" : eventType) + "\n" + (payload == null ? "" : payload))));
        return headers;
    }

    public static VerifiedWorkload verifyAsyncMessage(List<String> secrets, Map<String, String> headers,
                                                      String payload) {
        if (headers == null) throw new WorkloadIdentityException("Async message headers missing");
        String token = headers.get("X-CE-Workload-Token");
        VerifiedWorkload workload = verify(secrets, token, "event-bus", "events:consume", 60);
        String eventId = headers.getOrDefault("X-CE-Event-Id", "");
        String eventType = headers.getOrDefault("X-CE-Event-Type", "");
        String signature = headers.getOrDefault("X-CE-Event-Signature", "");
        String expected = null;
        for (String secret : secrets) {
            if (secret == null || secret.isBlank()) continue;
            String candidate = hex(hmac(secret, eventId + "\n" + eventType + "\n"
                + (payload == null ? "" : payload)));
            if (MessageDigest.isEqual(candidate.getBytes(StandardCharsets.UTF_8),
                signature.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8))) {
                expected = candidate;
                break;
            }
        }
        if (expected == null) throw new WorkloadIdentityException("Async event signature invalid");
        return workload;
    }

    private static byte[] hmac(String secret, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC unavailable", e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static Map<String, String> simpleClaims(String json) {
        Map<String, String> claims = new LinkedHashMap<>();
        String body = json.trim();
        if (body.startsWith("{") && body.endsWith("}")) body = body.substring(1, body.length() - 1);
        int i = 0;
        while (i < body.length()) {
            int keyStart = body.indexOf('"', i);
            if (keyStart < 0) break;
            int keyEnd = body.indexOf('"', keyStart + 1);
            if (keyEnd < 0) break;
            String key = body.substring(keyStart + 1, keyEnd);
            int colon = body.indexOf(':', keyEnd);
            if (colon < 0) break;
            int j = colon + 1;
            while (j < body.length() && Character.isWhitespace(body.charAt(j))) j++;
            String value;
            if (j < body.length() && body.charAt(j) == '"') {
                int end = body.indexOf('"', j + 1);
                if (end < 0) break;
                value = body.substring(j + 1, end);
                i = end + 1;
            } else {
                int end = j;
                while (end < body.length() && body.charAt(end) != ',' && body.charAt(end) != '}') end++;
                value = body.substring(j, end).trim();
                i = end + 1;
            }
            claims.put(key, value);
        }
        return claims;
    }

    private static long parseLong(String value) {
        try { return Long.parseLong(value == null ? "0" : value.trim()); }
        catch (NumberFormatException e) { throw new WorkloadIdentityException("Workload token time claim invalid"); }
    }

    private static String esc(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public record VerifiedWorkload(String caller, String issuer, String audience, String scope,
                                   long expiresAt, String jti) {}

    public static class WorkloadIdentityException extends RuntimeException {
        public WorkloadIdentityException(String message) { super(message); }
    }
}
