package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.PolicyRelease;
import com.deepcommerce.platform.policy.PolicyManifestVerifier;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Verifies signed policy release snapshots for Management using the shared
 * platform manifest verifier. Supports Ed25519 public keys (preferred) and
 * HMAC-SHA256 for local/dev compatibility. Verification is fail-closed when
 * the verification key is missing or any check fails.
 */
@Service
public class PolicySnapshotVerifier {

    private String signingSecret;
    private String signingPublicKey;

    @Autowired
    public PolicySnapshotVerifier(@Value("${ce.policy.signing-secret:}") String signingSecret) {
        this.signingSecret = signingSecret;
    }

    public PolicySnapshotVerifier() {
        this(null);
    }

    @Value("${ce.policy.signing-public-key:${CE_POLICY_SIGNING_PUBLIC_KEY:}}")
    public void setSigningPublicKey(String signingPublicKey) {
        this.signingPublicKey = signingPublicKey;
    }

    public void setSigningSecret(String signingSecret) {
        this.signingSecret = signingSecret;
    }

    public VerifiedPolicySnapshot verify(PolicyRelease release) {
        if (release == null) {
            throw new PolicyVerificationException("Policy release is required");
        }
        if (release.getRevokedAt() != null || "REVOKED".equalsIgnoreCase(release.getStatus())) {
            throw new PolicyVerificationException("Policy release is revoked: " + release.getReleaseNo());
        }
        if (!"ACTIVE".equalsIgnoreCase(release.getStatus())) {
            throw new PolicyVerificationException(
                    "Policy release is not active: " + release.getReleaseNo() + " (status=" + release.getStatus() + ")");
        }
        LocalDateTime now = LocalDateTime.now();
        if (release.getExpiresAt() == null) {
            throw new PolicyVerificationException("Policy release has no expiry: " + release.getReleaseNo());
        }
        if (!now.isBefore(release.getExpiresAt())) {
            throw new PolicyVerificationException(
                    "Policy release snapshot expired at " + release.getExpiresAt() + ": " + release.getReleaseNo());
        }
        if (PolicyCrypto.isBlank(release.getManifestJson()) || PolicyCrypto.isBlank(release.getManifestSignature())) {
            throw new PolicyVerificationException("Policy release has no signed manifest: " + release.getReleaseNo());
        }
        String secret = requireSigningSecret();
        String canonicalManifest = canonicalManifest(release.getManifestJson());
        PolicyManifestVerifier.VerifiedManifest verified;
        try {
            verified = PolicyManifestVerifier.verify(
                    release.getManifestJson(),
                    release.getReleaseNo(),
                    release.getContentHash(),
                    release.getManifestSignature(),
                    release.getTenantId(),
                    release.getMaisonId(),
                    release.getMarketId(),
                    release.getSellingEntityId(),
                    true,
                    now,
                    secret,
                    signingPublicKey);
        } catch (PolicyManifestVerifier.PolicyManifestException e) {
            throw new PolicyVerificationException(e.getMessage());
        }
        String releaseContentComputed;
        try {
            releaseContentComputed = PolicyCrypto.contentHash(release.getContentJson());
        } catch (RuntimeException e) {
            throw new PolicyVerificationException("Policy release content is not valid JSON", e);
        }
        if (!Objects.equals(release.getContentHash(), releaseContentComputed)) {
            throw new PolicyVerificationException("Policy release content hash mismatch");
        }
        LocalDateTime activatedAt = verified.activatedAt() != null ? verified.activatedAt() : release.getActivatedAt();
        return new VerifiedPolicySnapshot(
                release.getReleaseNo(),
                release.getTenantId(),
                release.getMaisonId(),
                release.getMarketId(),
                release.getSellingEntityId(),
                release.getContentHash(),
                release.getContentJson(),
                canonicalManifest,
                release.getManifestSignature(),
                activatedAt,
                release.getExpiresAt(),
                now);
    }

    public VerifiedPolicySnapshot verifySnapshot(PolicyRelease release) {
        return verify(release);
    }

    /**
     * Verifies a standalone signed manifest JSON payload without a backing database
     * entity. Requires a valid signature, content hash, scope and unexpired validity.
     */
    public VerifiedPolicySnapshot verify(String manifestJson, String signature) {
        if (PolicyCrypto.isBlank(manifestJson) || PolicyCrypto.isBlank(signature)) {
            throw new PolicyVerificationException("Policy manifest and signature are required");
        }
        String canonicalManifest = canonicalManifest(manifestJson);
        JsonNode manifest;
        try {
            manifest = PolicyCrypto.parseJson(canonicalManifest);
        } catch (RuntimeException e) {
            throw new PolicyVerificationException("Policy manifest is not valid JSON", e);
        }
        String releaseNo = PolicyManifestVerifier.text(manifest, "releaseNo");
        String contentHash = PolicyManifestVerifier.text(manifest, "contentHash");
        JsonNode scope = manifest.get("scope");
        if (PolicyCrypto.isBlank(releaseNo) || PolicyCrypto.isBlank(contentHash)
                || scope == null || !scope.isObject()) {
            throw new PolicyVerificationException("Policy manifest missing required releaseNo/contentHash/scope");
        }
        String tenantId = PolicyManifestVerifier.text(scope, "tenantId");
        String maisonId = PolicyManifestVerifier.text(scope, "maisonId");
        if (PolicyCrypto.isBlank(tenantId) || PolicyCrypto.isBlank(maisonId)) {
            throw new PolicyVerificationException("Policy manifest scope is missing tenantId/maisonId");
        }
        String secret = requireSigningSecret();
        LocalDateTime now = LocalDateTime.now();
        PolicyManifestVerifier.VerifiedManifest verified;
        try {
            verified = PolicyManifestVerifier.verify(
                    canonicalManifest,
                    releaseNo,
                    contentHash,
                    signature,
                    tenantId,
                    maisonId,
                    PolicyManifestVerifier.text(scope, "marketId"),
                    PolicyManifestVerifier.text(scope, "sellingEntityId"),
                    true,
                    now,
                    secret,
                    signingPublicKey);
        } catch (PolicyManifestVerifier.PolicyManifestException e) {
            throw new PolicyVerificationException(e.getMessage());
        }
        return new VerifiedPolicySnapshot(
                releaseNo,
                verified.tenantId(),
                verified.maisonId(),
                verified.marketId(),
                verified.sellingEntityId(),
                verified.contentHash(),
                verified.contentJson(),
                canonicalManifest,
                signature,
                verified.activatedAt(),
                verified.expiresAt(),
                now);
    }

    public VerifiedPolicySnapshot verify(String manifestJson, String signature, String expectedContentHash) {
        VerifiedPolicySnapshot snapshot = verify(manifestJson, signature);
        if (!Objects.equals(expectedContentHash, snapshot.contentHash())) {
            throw new PolicyVerificationException("Policy snapshot contentHash does not match expected hash");
        }
        return snapshot;
    }

    public boolean verifySignature(String manifestJson, String signature) {
        if (PolicyCrypto.isBlank(manifestJson) || PolicyCrypto.isBlank(signature)) {
            return false;
        }
        try {
            String canonicalManifest = PolicyCrypto.canonicalJson(manifestJson);
            String secret = resolveSigningSecret();
            if (PolicyCrypto.isBlank(secret) && PolicyCrypto.isBlank(signingPublicKey)) {
                return false;
            }
            return PolicyCrypto.verify(canonicalManifest, signature, secret, signingPublicKey);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public boolean isValid(PolicyRelease release) {
        try {
            verify(release);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private String canonicalManifest(String manifestJson) {
        try {
            return PolicyCrypto.canonicalJson(manifestJson);
        } catch (RuntimeException e) {
            throw new PolicyVerificationException("Policy manifest is not valid JSON", e);
        }
    }

    private String requireSigningSecret() {
        String secret = resolveSigningSecret();
        if (PolicyCrypto.isBlank(secret) && PolicyCrypto.isBlank(signingPublicKey)) {
            throw new IllegalStateException(
                    "Policy signing secret is not configured: set ce.policy.signing-secret (or CE_POLICY_SIGNING_SECRET)");
        }
        return secret;
    }

    private String resolveSigningSecret() {
        if (!PolicyCrypto.isBlank(signingSecret)) {
            return signingSecret;
        }
        String fromProperty = System.getProperty("ce.policy.signing-secret");
        if (!PolicyCrypto.isBlank(fromProperty)) {
            return fromProperty;
        }
        return System.getenv("CE_POLICY_SIGNING_SECRET");
    }

    public record VerifiedPolicySnapshot(
            String releaseNo,
            String tenantId,
            String maisonId,
            String marketId,
            String sellingEntityId,
            String contentHash,
            String contentJson,
            String manifestJson,
            String manifestSignature,
            LocalDateTime activatedAt,
            LocalDateTime expiresAt,
            LocalDateTime verifiedAt) {

        public String content() {
            return contentJson;
        }

        public String signature() {
            return manifestSignature;
        }
    }
}
