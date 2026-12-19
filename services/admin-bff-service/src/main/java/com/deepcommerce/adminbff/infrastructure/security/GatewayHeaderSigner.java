package com.deepcommerce.adminbff.infrastructure.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Canonical signing contract for identity headers injected by a trusted private gateway
 * (for example Kong pre-function or an Istio ext_authz proxy).
 *
 * <p>Canonical string (LF-separated, missing values become empty strings):</p>
 * <pre>
 * userId
 * username
 * roles
 * tenant
 * maison
 * storeScope
 * channelScope
 * brandScope
 * method
 * path
 * timestamp
 * </pre>
 * Signature is lowercase hex {@code HMAC_SHA256(gatewaySecret, canonical)} (an optional
 * {@code sha256=} prefix is accepted on input).
 */
public final class GatewayHeaderSigner {

    private GatewayHeaderSigner() {
    }

    public static String canonical(String userId, String username, String roles, String tenant,
                                   String maison, String storeScope, String channelScope,
                                   String brandScope, String method, String path, String timestamp) {
        return String.join("\n",
            safe(userId), safe(username), safe(roles), safe(tenant), safe(maison),
            safe(storeScope), safe(channelScope), safe(brandScope), safe(method), safe(path), safe(timestamp));
    }

    public static String sign(String secret, String canonical) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("Gateway signing secret is not configured");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign gateway headers", e);
        }
    }

    public static boolean verify(String secret, String canonical, String providedSignature) {
        if (secret == null || secret.isBlank() || providedSignature == null || providedSignature.isBlank()) {
            return false;
        }
        String expected = sign(secret, canonical);
        String provided = providedSignature.trim();
        if (provided.regionMatches(true, 0, "sha256=", 0, 7)) {
            provided = provided.substring(7);
        }
        byte[] a = expected.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        byte[] b = provided.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(a, b);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
