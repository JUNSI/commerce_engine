package com.deepcommerce.payment.application.callback;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Verifies PSP callbacks using HMAC-SHA256 with a timestamp window and nonce replay protection.
 *
 * <p>Canonical signing string: {@code provider + "\n" + timestamp + "\n" + nonce + "\n" + payload},
 * where {@code provider} is normalized (for example {@code wechat}, {@code alipay},
 * {@code unionpay}, {@code cod}). Signatures are lowercase hex (an optional {@code sha256=}
 * prefix is accepted). Verification fails closed when enabled and the provider secret is
 * missing or any signature/timestamp/nonce check fails.</p>
 */
@Slf4j
@Component
public class PaymentCallbackVerifier {

    public record VerifiedCallback(
        String provider,
        String payload,
        String payloadHash,
        String timestamp,
        String nonce
    ) {
    }

    @Value("${ce.payment.callback.wechat.platform-public-key:}")
    private String wechatPlatformPublicKey;

    @Value("${ce.payment.callback.alipay.alipay-public-key:}")
    private String alipayPublicKey;

    private final boolean enabled;
    private final long toleranceSeconds;
    private final Map<String, String> secrets;
    private final ConcurrentMap<String, Long> seenNonces = new ConcurrentHashMap<>();

    public PaymentCallbackVerifier(
            @Value("${ce.payment.callback.verify.enabled:true}") boolean enabled,
            @Value("${ce.payment.callback.verify.tolerance-seconds:300}") long toleranceSeconds,
            @Value("${ce.payment.callback.wechat.secret:}") String wechatSecret,
            @Value("${ce.payment.callback.alipay.secret:}") String alipaySecret,
            @Value("${ce.payment.callback.unionpay.secret:}") String unionpaySecret,
            @Value("${ce.payment.callback.cod.secret:}") String codSecret) {
        this.enabled = enabled;
        this.toleranceSeconds = toleranceSeconds > 0 ? toleranceSeconds : 300;
        Map<String, String> configured = new HashMap<>();
        putSecret(configured, "wechat", wechatSecret);
        putSecret(configured, "alipay", alipaySecret);
        putSecret(configured, "unionpay", unionpaySecret);
        putSecret(configured, "cod", codSecret);
        this.secrets = Collections.unmodifiableMap(configured);
    }

    public VerifiedCallback verify(String provider, String payload, Map<String, String> headers) {
        if (payload == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Callback payload is required");
        }
        String normalizedProvider = CallbackPayloadUtils.normalizeProvider(provider);
        String payloadHash = sha256(payload);
        if (!enabled) {
            return new VerifiedCallback(normalizedProvider, payload, payloadHash,
                firstHeader(headers, timestampHeaders(normalizedProvider)),
                firstHeader(headers, nonceHeaders(normalizedProvider)));
        }

        boolean wechatRsa = "wechat".equals(normalizedProvider)
            && wechatPlatformPublicKey != null && !wechatPlatformPublicKey.isBlank();
        boolean alipayRsa = "alipay".equals(normalizedProvider)
            && alipayPublicKey != null && !alipayPublicKey.isBlank();
        String secret = secrets.get(normalizedProvider);
        if (!wechatRsa && !alipayRsa && (secret == null || secret.isBlank())) {
            log.warn("[CallbackVerify] Verification secret is not configured for provider={}", normalizedProvider);
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Callback verification is not configured for provider: " + normalizedProvider);
        }

        String signature = firstHeader(headers, signatureHeaders(normalizedProvider));
        if (signature == null && alipayRsa) {
            String fromBody = extractAlipayBodySign(payload);
            if (fromBody != null) {
                signature = fromBody;
            }
        }
        if (signature == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Missing callback signature header for provider: " + normalizedProvider);
        }
        String timestamp = firstHeader(headers, timestampHeaders(normalizedProvider));
        if (timestamp == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Missing callback timestamp header for provider: " + normalizedProvider);
        }
        String nonce = firstHeader(headers, nonceHeaders(normalizedProvider));
        if (nonce == null && !alipayRsa) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Missing callback nonce header for provider: " + normalizedProvider);
        }
        if (nonce != null && nonce.length() > 128) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Callback nonce is too long");
        }

        long timestampSeconds = parseTimestamp(timestamp, normalizedProvider);
        long now = Instant.now().getEpochSecond();
        if (Math.abs(now - timestampSeconds) > toleranceSeconds) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Callback timestamp is outside the allowed window for provider: " + normalizedProvider);
        }

        boolean signatureValid;
        if (wechatRsa) {
            signatureValid = PspRsaSignatureVerifier.verifyWechatV3(
                wechatPlatformPublicKey, timestamp, nonce, payload, signature);
        } else if (alipayRsa) {
            signatureValid = PspRsaSignatureVerifier.verifyAlipayNotify(alipayPublicKey, payload, signature);
        } else {
            String expected = sign(normalizedProvider, timestamp, nonce, payload, secret);
            String provided = signature.regionMatches(true, 0, "sha256=", 0, "sha256=".length())
                ? signature.substring("sha256=".length()) : signature;
            signatureValid = constantTimeEquals(expected, provided);
        }
        if (!signatureValid) {
            log.warn("[CallbackVerify] Invalid callback signature for provider={}", normalizedProvider);
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Invalid callback signature for provider: " + normalizedProvider);
        }

        if (nonce != null) {
            consumeNonce(normalizedProvider, nonce, now);
        } else {
            consumeNonce(normalizedProvider, "payload:" + payloadHash, now);
        }
        return new VerifiedCallback(normalizedProvider, payload, payloadHash, timestamp, nonce);
    }

    private static String extractAlipayBodySign(String payload) {
        if (payload == null) {
            return null;
        }
        String trimmed = payload.trim();
        if (!trimmed.startsWith("{")) {
            for (String pair : payload.split("&")) {
                int idx = pair.indexOf('=');
                if (idx > 0 && "sign".equals(pair.substring(0, idx))) {
                    try {
                        return java.net.URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                    } catch (Exception ignored) {
                        return pair.substring(idx + 1);
                    }
                }
            }
        }
        return null;
    }

    private void consumeNonce(String provider, String nonce, long now) {
        String key = provider + ":" + nonce;
        synchronized (seenNonces) {
            seenNonces.entrySet().removeIf(entry -> entry.getValue() < now);
            Long expiry = seenNonces.get(key);
            if (expiry != null && expiry >= now) {
                log.warn("[CallbackVerify] Replayed callback nonce for provider={}", provider);
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Callback replay detected for provider: " + provider);
            }
            seenNonces.put(key, now + toleranceSeconds);
        }
    }

    private static long parseTimestamp(String raw, String provider) {
        String value = raw.trim();
        try {
            long numeric = Long.parseLong(value);
            return numeric > 10_000_000_000L ? numeric / 1000L : numeric;
        } catch (NumberFormatException ignored) {
            // try ISO-8601 below
        }
        try {
            return Instant.parse(value).getEpochSecond();
        } catch (DateTimeParseException ignored) {
            // try offset datetime below
        }
        try {
            return OffsetDateTime.parse(value).toInstant().getEpochSecond();
        } catch (DateTimeParseException ignored) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Invalid callback timestamp for provider: " + provider);
        }
    }

    private static String sign(String provider, String timestamp, String nonce, String payload, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String canonical = provider + "\n" + timestamp + "\n" + nonce + "\n" + payload;
            return HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", e);
        }
    }

    private static boolean constantTimeEquals(String expected, String provided) {
        if (provided == null) {
            return false;
        }
        byte[] expectedBytes = expected.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        byte[] providedBytes = provided.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedBytes, providedBytes);
    }

    private static void putSecret(Map<String, String> target, String provider, String secret) {
        if (secret != null && !secret.isBlank()) {
            target.put(provider, secret);
        }
    }

    private static String firstHeader(Map<String, String> headers, String... names) {
        if (headers == null) {
            return null;
        }
        for (String name : names) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                    String value = entry.getValue();
                    if (value != null && !value.trim().isEmpty()) {
                        return value.trim();
                    }
                }
            }
        }
        return null;
    }

    private static String[] signatureHeaders(String provider) {
        return switch (provider) {
            case "wechat" -> new String[] {"Wechatpay-Signature", "X-Wechatpay-Signature", "X-Signature", "X-CE-Signature"};
            case "alipay" -> new String[] {"X-Alipay-Signature", "Alipay-Signature", "X-Signature", "X-CE-Signature"};
            case "unionpay" -> new String[] {"X-Unionpay-Signature", "Unionpay-Signature", "X-Signature", "X-CE-Signature"};
            case "cod" -> new String[] {"X-Cod-Signature", "X-Signature", "X-CE-Signature"};
            default -> new String[] {"X-Signature", "X-CE-Signature"};
        };
    }

    private static String[] timestampHeaders(String provider) {
        if ("wechat".equals(provider)) {
            return new String[] {"Wechatpay-Timestamp", "X-Timestamp", "X-CE-Timestamp", "Timestamp"};
        }
        return new String[] {"X-Timestamp", "X-CE-Timestamp", "Timestamp", "Wechatpay-Timestamp"};
    }

    private static String[] nonceHeaders(String provider) {
        if ("wechat".equals(provider)) {
            return new String[] {"Wechatpay-Nonce", "X-Nonce", "X-CE-Nonce", "Nonce"};
        }
        return new String[] {"X-Nonce", "X-CE-Nonce", "Nonce", "Wechatpay-Nonce"};
    }

    public static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
