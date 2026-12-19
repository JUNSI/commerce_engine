package com.deepcommerce.adapterframework.callback;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CallbackSignatureVerifierTest {

    private static final String SECRET = "test-callback-secret";
    private static final Instant NOW = Instant.parse("2026-12-19T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private CallbackSignatureVerifier verifier(boolean enabled, String secret, Duration window) {
        return new CallbackSignatureVerifier(enabled, secret, window, CLOCK);
    }

    @Test
    void acceptsValidSignatureWithinWindow() {
        String body = "{\"orderNo\":\"ORD-1\",\"status\":\"PAID\"}";
        String timestamp = String.valueOf(NOW.getEpochSecond());
        CallbackSignatureVerifier verifier = verifier(true, SECRET, Duration.ofSeconds(300));

        String signature = verifier.sign(body, timestamp);

        assertTrue(verifier.verify(body, timestamp, signature));
        assertTrue(verifier.verify(body, timestamp, "sha256=" + signature));
        assertTrue(verifier.verify(body, timestamp, signature.toUpperCase()));
    }

    @Test
    void acceptsMillisecondTimestampWithinWindow() {
        String body = "{\"orderNo\":\"ORD-2\"}";
        String timestamp = String.valueOf(NOW.toEpochMilli());
        CallbackSignatureVerifier verifier = verifier(true, SECRET, Duration.ofSeconds(300));

        String signature = verifier.sign(body, timestamp);

        assertTrue(verifier.verify(body, timestamp, signature));
    }

    @Test
    void rejectsStaleOrFutureTimestamp() {
        String body = "{\"orderNo\":\"ORD-3\"}";
        CallbackSignatureVerifier verifier = verifier(true, SECRET, Duration.ofSeconds(300));

        String stale = String.valueOf(NOW.minusSeconds(301).getEpochSecond());
        String future = String.valueOf(NOW.plusSeconds(301).getEpochSecond());

        assertFalse(verifier.verify(body, stale, verifier.sign(body, stale)));
        assertFalse(verifier.verify(body, future, verifier.sign(body, future)));
    }

    @Test
    void rejectsMissingOrMalformedInputs() {
        String body = "{\"orderNo\":\"ORD-4\"}";
        String timestamp = String.valueOf(NOW.getEpochSecond());
        CallbackSignatureVerifier verifier = verifier(true, SECRET, Duration.ofSeconds(300));
        String valid = verifier.sign(body, timestamp);

        assertFalse(verifier.verify(body, timestamp, "0".repeat(64)));
        assertFalse(verifier.verify(body + "tampered", timestamp, valid));
        assertFalse(verifier.verify(body, null, valid));
        assertFalse(verifier.verify(body, timestamp, null));
        assertFalse(verifier.verify(body, "not-a-timestamp", valid));
        assertFalse(verifier.verify(body, timestamp, "sha256=zzzz"));
        assertFalse(verifier.verify(body, timestamp, "deadbeef"));
        assertFalse(verifier.verify(null, timestamp, valid));
    }

    @Test
    void failsClosedWhenEnabledWithoutSecret() {
        String body = "{\"orderNo\":\"ORD-5\"}";
        String timestamp = String.valueOf(NOW.getEpochSecond());
        CallbackSignatureVerifier missingSecret = verifier(true, "", Duration.ofSeconds(300));

        assertFalse(missingSecret.verify(body, timestamp, "a".repeat(64)));
    }

    @Test
    void bypassesOnlyWhenVerificationExplicitlyDisabled() {
        CallbackSignatureVerifier disabled = verifier(false, null, Duration.ofSeconds(300));

        assertTrue(disabled.verify("body", "timestamp", "signature"));
        assertFalse(disabled.isEnabled());
    }
}
