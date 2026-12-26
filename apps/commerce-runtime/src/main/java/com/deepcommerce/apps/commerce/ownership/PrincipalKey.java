package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Exact, versioned identity binding. Never persist a bearer token or a raw subject. */
final class PrincipalKey {
    private PrincipalKey() {}

    static byte[] digest(Kind kind, String issuer, String subject) {
        if ((kind != Kind.CUSTOMER && kind != Kind.GUEST)
                || issuer == null || issuer.isBlank() || subject == null || subject.isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            append(digest, "commerce.ownership.v1");
            append(digest, kind.name());
            append(digest, issuer);
            append(digest, subject);
            return digest.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required for principal ownership", e);
        }
    }

    // Frame each exact Java string as a big-endian length followed by UTF-16 code units.
    private static void append(MessageDigest digest, String value) {
        for (int shift = 24; shift >= 0; shift -= 8) digest.update((byte) (value.length() >>> shift));
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            digest.update((byte) (c >>> 8));
            digest.update((byte) c);
        }
    }
}
