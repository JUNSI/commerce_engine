package com.deepcommerce.common.web.security;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class InternalServiceAuthTest {

    private static final String SECRET = "internal-signing-secret-32-bytes!!";

    @Test
    void signedHeadersVerifyAndRejectTampering() {
        String body = "{\"externalId\":\"MA-1\"}";
        Instant now = Instant.now();
        Map<String, String> headers = InternalServiceAuth.sign(
            SECRET, "management-runtime", "identity:sync", "POST",
            "/admin/api/v1/internal/revocations", body, now);
        String ts = headers.get(InternalServiceAuth.HEADER_TIMESTAMP);
        String sig = headers.get(InternalServiceAuth.HEADER_SIGNATURE);
        assertTrue(InternalServiceAuth.verify(SECRET, 300, "management-runtime", "identity:sync",
            "POST", "/admin/api/v1/internal/revocations", body, ts, sig));
        assertFalse(InternalServiceAuth.verify(SECRET, 300, "management-runtime", "identity:sync",
            "POST", "/admin/api/v1/internal/revocations", body + "x", ts, sig));
        assertFalse(InternalServiceAuth.verify(SECRET, 300, "other-service", "identity:sync",
            "POST", "/admin/api/v1/internal/revocations", body, ts, sig));
        assertFalse(InternalServiceAuth.verify("wrong-secret-32-bytes-value!!", 300, "management-runtime",
            "identity:sync", "POST", "/admin/api/v1/internal/revocations", body, ts, sig));
    }

    @Test
    void nonceReplayIsRejectedAndKeyRotationAcceptsPreviousKey() {
        String body = "{\"revoke\":\"u1\"}";
        Instant now = Instant.now();
        String nonce = InternalServiceAuth.newNonce();
        Map<String, String> headers = InternalServiceAuth.signWithNonce(
            SECRET, "management-runtime", "identity:sync", "POST",
            "/admin/api/v1/internal/revocations", body, now, nonce);
        assertTrue(InternalServiceAuth.verifyWithNonce(SECRET, 300, "management-runtime", "identity:sync",
            "POST", "/admin/api/v1/internal/revocations", body,
            headers.get(InternalServiceAuth.HEADER_TIMESTAMP), nonce,
            headers.get(InternalServiceAuth.HEADER_SIGNATURE)));
        assertFalse(InternalServiceAuth.verifyWithNonce(SECRET, 300, "management-runtime", "identity:sync",
            "POST", "/admin/api/v1/internal/revocations", body,
            headers.get(InternalServiceAuth.HEADER_TIMESTAMP), nonce,
            headers.get(InternalServiceAuth.HEADER_SIGNATURE)), "replayed nonce must be rejected");

        String nonce2 = InternalServiceAuth.newNonce();
        Map<String, String> rotated = InternalServiceAuth.signWithNonce(
            "rotated-secret-32-bytes-minimum!!", "management-runtime", "identity:sync", "POST",
            "/admin/api/v1/internal/revocations", body, now, nonce2);
        assertTrue(InternalServiceAuth.verifyWithAnyKey(
            java.util.List.of(SECRET, "rotated-secret-32-bytes-minimum!!"), 300,
            "management-runtime", "identity:sync", "POST", "/admin/api/v1/internal/revocations", body,
            rotated.get(InternalServiceAuth.HEADER_TIMESTAMP), nonce2,
            rotated.get(InternalServiceAuth.HEADER_SIGNATURE)));
    }

    @Test
    void expiredTimestampAndInsufficientScopeAreRejected() {
        String body = "{}";
        Instant old = Instant.now().minusSeconds(600);
        Map<String, String> headers = InternalServiceAuth.sign(
            SECRET, "management-runtime", "identity:sync", "POST", "/path", body, old);
        assertFalse(InternalServiceAuth.verify(SECRET, 300, "management-runtime", "identity:sync",
            "POST", "/path", body, headers.get(InternalServiceAuth.HEADER_TIMESTAMP),
            headers.get(InternalServiceAuth.HEADER_SIGNATURE)));
        assertFalse(InternalServiceAuth.scopeAllowed("order:read payment:read", "identity:sync"));
        assertTrue(InternalServiceAuth.scopeAllowed("identity:sync", "identity:sync"));
        assertTrue(InternalServiceAuth.scopeAllowed("*", "identity:sync"));
    }
}
