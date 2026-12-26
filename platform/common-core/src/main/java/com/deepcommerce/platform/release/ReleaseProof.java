package com.deepcommerce.platform.release;

import com.deepcommerce.platform.ownership.ScopeIdentifier;
import com.deepcommerce.platform.release.ReleaseManifest.Workspace;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Base64;
import java.util.Objects;

/** Proof issued by the release authority. The manifest digest binds all four component versions. */
public record ReleaseProof(Claims claims, String signature) {
    private static final ObjectMapper JSON = new ObjectMapper();
    public enum Audience { COMMERCE, PAYMENT, INTEGRATION }
    public enum Action { ACTIVATE, REVOKE }

    public record Claims(String keyId, Audience audience, Action action, Workspace workspace, String releaseId,
                         long issuedAt, long expiresAt) {
        public Claims {
            Objects.requireNonNull(audience);
            Objects.requireNonNull(action);
            Objects.requireNonNull(workspace);
            ReleaseManifest.digest(releaseId);
            // A revocation has no automatic expiry. Restoration requires a different release.
            if (!ScopeIdentifier.isExact(keyId) || issuedAt <= 0
                    || (action == Action.ACTIVATE ? expiresAt <= issuedAt : expiresAt != 0)) {
                throw new IllegalArgumentException("Invalid release proof");
            }
        }

        /** Domain separation prevents accepting unrelated signed messages as release decisions. */
        public byte[] signingBytes() {
            try {
                return ("CE-RELEASE-PROOF-V1\n" + JSON.writeValueAsString(this)).getBytes(StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IllegalStateException("Cannot encode release claims", e);
            }
        }
    }

    public ReleaseProof {
        Objects.requireNonNull(claims);
        if (signature == null || !signature.matches("[A-Za-z0-9_-]{86}")) {
            throw new IllegalArgumentException("Invalid Ed25519 signature encoding");
        }
    }

    public void verify(PublicKey trustedKey, Audience audience, Action action, Workspace workspace, String id) {
        if (trustedKey == null || claims.audience() != audience || claims.action() != action
                || !claims.workspace().equals(workspace) || !claims.releaseId().equals(id)) {
            throw new SecurityException("Untrusted release scope");
        }
        try {
            var verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(trustedKey);
            verifier.update(claims.signingBytes());
            byte[] decoded = Base64.getUrlDecoder().decode(signature);
            if (!Base64.getUrlEncoder().withoutPadding().encodeToString(decoded).equals(signature)
                    || !verifier.verify(decoded)) throw new SecurityException("Invalid release signature");
        } catch (GeneralSecurityException invalid) {
            throw new SecurityException("Cannot verify release proof", invalid);
        }
    }

    public byte[] encode() {
        try {
            return JSON.writeValueAsBytes(this);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot encode release proof", e);
        }
    }

    public static ReleaseProof decode(byte[] bytes) {
        try {
            var proof = JSON.readValue(bytes, ReleaseProof.class);
            if (!java.util.Arrays.equals(bytes, proof.encode())) throw new SecurityException("Noncanonical proof");
            return proof;
        } catch (IOException e) {
            throw new SecurityException("Unreadable release proof", e);
        }
    }
}
