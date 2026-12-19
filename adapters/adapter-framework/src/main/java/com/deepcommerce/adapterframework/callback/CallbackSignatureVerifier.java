package com.deepcommerce.adapterframework.callback;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;

/**
 * HMAC-SHA256 verifier for inbound integration callbacks.
 *
 * <p>Signature contract: {@code sha256=<hex>} (prefix optional) where the signed content is
 * {@code timestamp + "." + rawBody}. The timestamp is a Unix epoch value (seconds; milliseconds are
 * accepted when the value is large enough) and must fall within {@code window} of the current time.
 * Comparisons are constant-time. When verification is enabled and no secret is configured the
 * verifier fails closed.</p>
 */
@Slf4j
@Component
public class CallbackSignatureVerifier {

    public static final long DEFAULT_WINDOW_SECONDS = 300L;
    private static final long MILLIS_THRESHOLD = 10_000_000_000L;
    private static final String PREFIX = "sha256=";

    private final boolean enabled;
    private final String secret;
    private final Duration window;
    private final Clock clock;

    @Autowired
    public CallbackSignatureVerifier(
            @Value("${ce.integration.callback.verify.enabled:true}") boolean enabled,
            @Value("${ce.integration.callback.secret:${CE_INTEGRATION_CALLBACK_SECRET:}}") String secret,
            @Value("${ce.integration.callback.timestamp-window-seconds:300}") long windowSeconds) {
        this(enabled, secret, Duration.ofSeconds(windowSeconds > 0 ? windowSeconds : DEFAULT_WINDOW_SECONDS),
                Clock.systemUTC());
    }

    public CallbackSignatureVerifier(boolean enabled, String secret, Duration window) {
        this(enabled, secret, window, Clock.systemUTC());
    }

    public CallbackSignatureVerifier(boolean enabled, String secret, Duration window, Clock clock) {
        this.enabled = enabled;
        this.secret = secret == null ? null : secret.trim();
        this.window = window == null ? Duration.ofSeconds(DEFAULT_WINDOW_SECONDS) : window;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean hasSecret() {
        return secret != null && !secret.isBlank();
    }

    /**
     * Verify a callback payload against its timestamp and signature headers.
     *
     * @return {@code true} when verification succeeds; {@code false} for any missing, expired,
     * malformed or mismatched input, and whenever verification is enabled without a configured secret.
     */
    public boolean verify(String payload, String timestamp, String signature) {
        if (!enabled) {
            log.debug("Callback signature verification is disabled by configuration");
            return true;
        }
        if (!hasSecret()) {
            log.error("Callback signature verification is enabled but ce.integration.callback.secret is not configured; failing closed");
            return false;
        }
        if (payload == null || timestamp == null || timestamp.isBlank() || signature == null || signature.isBlank()) {
            return false;
        }

        String trimmedTimestamp = timestamp.trim();
        Long timestampEpochMillis = parseTimestampMillis(trimmedTimestamp);
        if (timestampEpochMillis == null) {
            return false;
        }
        long now = clock.instant().toEpochMilli();
        long windowMillis = window.toMillis();
        if (Math.abs(now - timestampEpochMillis) > windowMillis) {
            return false;
        }

        byte[] provided = decodeSignature(signature);
        if (provided == null) {
            return false;
        }
        byte[] expected = hmacSha256(secret, trimmedTimestamp + "." + payload);
        return MessageDigest.isEqual(expected, provided);
    }

    /**
     * Produce the lowercase hex HMAC-SHA256 signature for tests/tools. Not intended as an inbound API.
     */
    public String sign(String payload, String timestamp) {
        if (!hasSecret()) {
            throw new IllegalStateException("Callback secret is not configured");
        }
        return HexFormat.of().formatHex(hmacSha256(secret, timestamp + "." + payload));
    }

    private Long parseTimestampMillis(String timestamp) {
        String value = timestamp;
        if (value.startsWith("t=")) {
            value = value.substring(2).trim();
        }
        try {
            long parsed = Long.parseLong(value);
            if (parsed <= 0) {
                return null;
            }
            return parsed >= MILLIS_THRESHOLD ? parsed : parsed * 1000L;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private byte[] decodeSignature(String signature) {
        String value = signature.trim();
        if (value.toLowerCase(Locale.ROOT).startsWith(PREFIX)) {
            value = value.substring(PREFIX.length()).trim();
        }
        if (value.length() != 64) {
            return null;
        }
        try {
            return HexFormat.of().parseHex(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static byte[] hmacSha256(String secret, String content) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(content.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("Unable to compute callback HMAC-SHA256", e);
        }
    }
}
