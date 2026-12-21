package com.deepcommerce.configuration;

import com.deepcommerce.configuration.application.service.PolicyCrypto;
import com.deepcommerce.configuration.application.service.PolicySnapshotVerifier;
import com.deepcommerce.configuration.application.service.PolicyVerificationException;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PolicySnapshotVerifierTest {

    private static final String SECRET = "unit-test-secret";

    @Test
    void verifiesValidSignedManifestAndRejectsTampering() {
        PolicySnapshotVerifier verifier = new PolicySnapshotVerifier(SECRET);
        LocalDateTime activatedAt = LocalDateTime.now();
        LocalDateTime expiresAt = activatedAt.plusHours(24);
        String contentJson = "{\"b\":2,\"a\":1}";
        String contentHash = PolicyCrypto.contentHash(contentJson);

        Map<String, Object> manifest = new TreeMap<>();
        manifest.put("releaseNo", "REL-TEST");
        manifest.put("contentHash", contentHash);
        manifest.put("content", PolicyCrypto.parseJson(contentJson));
        manifest.put("activatedAt", activatedAt.toString());
        manifest.put("expiresAt", expiresAt.toString());
        manifest.put("scope", Map.of("tenantId", "t1", "maisonId", "m1"));
        String manifestJson = PolicyCrypto.canonicalJsonObject(manifest);
        String signature = PolicyCrypto.hmacSha256Hex(manifestJson, SECRET);

        PolicySnapshotVerifier.VerifiedPolicySnapshot snapshot = verifier.verify(manifestJson, signature);
        assertThat(snapshot.releaseNo()).isEqualTo("REL-TEST");
        assertThat(snapshot.tenantId()).isEqualTo("t1");
        assertThat(snapshot.contentHash()).isEqualTo(contentHash);
        assertThat(verifier.verifySignature(manifestJson, signature)).isTrue();

        assertThatThrownBy(() -> verifier.verify(manifestJson, "deadbeef"))
                .isInstanceOf(PolicyVerificationException.class)
                .hasMessageContaining("signature");

        String tamperedManifest = manifestJson.replace("\"contentHash\":\"" + contentHash + "\"",
                "\"contentHash\":\"" + "0".repeat(64) + "\"");
        assertThatThrownBy(() -> verifier.verify(tamperedManifest, signature))
                .isInstanceOf(PolicyVerificationException.class);
    }

    @Test
    void rejectsExpiredManifestAndMissingSecret() {
        LocalDateTime activatedAt = LocalDateTime.now().minusHours(2);
        LocalDateTime expiresAt = LocalDateTime.now().minusHours(1);
        String contentJson = "{\"a\":1}";
        Map<String, Object> manifest = new TreeMap<>();
        manifest.put("releaseNo", "REL-OLD");
        manifest.put("contentHash", PolicyCrypto.contentHash(contentJson));
        manifest.put("content", PolicyCrypto.parseJson(contentJson));
        manifest.put("activatedAt", activatedAt.toString());
        manifest.put("expiresAt", expiresAt.toString());
        manifest.put("scope", Map.of("tenantId", "t1", "maisonId", "m1"));
        String manifestJson = PolicyCrypto.canonicalJsonObject(manifest);
        String signature = PolicyCrypto.hmacSha256Hex(manifestJson, SECRET);

        PolicySnapshotVerifier verifier = new PolicySnapshotVerifier(SECRET);
        assertThatThrownBy(() -> verifier.verify(manifestJson, signature))
                .isInstanceOf(PolicyVerificationException.class)
                .hasMessageContaining("expired");

        PolicySnapshotVerifier noSecret = new PolicySnapshotVerifier("");
        assertThatThrownBy(() -> noSecret.verify(manifestJson, signature))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("signing secret");
        assertThat(noSecret.verifySignature(manifestJson, signature)).isFalse();
    }

    @Test
    void verifiesEd25519SignedManifestWithoutSharedHmacSecret() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("Ed25519");
        KeyPair pair = generator.generateKeyPair();
        String privateKey = Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
        String publicKey = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());

        LocalDateTime activatedAt = LocalDateTime.now();
        LocalDateTime expiresAt = activatedAt.plusHours(24);
        String contentJson = "{\"a\":1}";
        String contentHash = PolicyCrypto.contentHash(contentJson);
        Map<String, Object> manifest = new TreeMap<>();
        manifest.put("releaseNo", "REL-ED");
        manifest.put("contentHash", contentHash);
        manifest.put("content", PolicyCrypto.parseJson(contentJson));
        manifest.put("activatedAt", activatedAt.toString());
        manifest.put("expiresAt", expiresAt.toString());
        manifest.put("scope", Map.of("tenantId", "t1", "maisonId", "m1"));
        String manifestJson = PolicyCrypto.canonicalJsonObject(manifest);
        String signature = PolicyCrypto.sign(manifestJson, "", privateKey);

        PolicySnapshotVerifier verifier = new PolicySnapshotVerifier("");
        verifier.setSigningPublicKey(publicKey);
        PolicySnapshotVerifier.VerifiedPolicySnapshot snapshot = verifier.verify(manifestJson, signature);
        assertThat(snapshot.releaseNo()).isEqualTo("REL-ED");
        assertThat(verifier.verifySignature(manifestJson, signature)).isTrue();
        assertThatThrownBy(() -> verifier.verify(manifestJson, "AAAA")).isInstanceOf(PolicyVerificationException.class);
    }
}
