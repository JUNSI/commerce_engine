package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.PolicyRelease;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Objects;

/**
 * Verifies signed policy release snapshots for Management and runtime
 * consumers. Checks HMAC-SHA256 signature, canonical content hash, validity
 * window (expiry) and revocation state. Verification is fail-closed when the
 * signing secret is missing or any check fails.
 */
@Service
public class PolicySnapshotVerifier {

    private String signingSecret;

    private String signingPublicKey;

    @Autowired
    public PolicySnapshotVerifier(@Value("${ce.policy.signing-secret:}") String signingSecret) {
        this.signingSecret = signingSecret;
    }

    @Value("${ce.policy.signing-public-key:${CE_POLICY_SIGNING_PUBLIC_KEY:}}")
    public void setSigningPublicKey(String signingPublicKey) {
        this.signingPublicKey = signingPublicKey;
    }

    /**
     * No-arg constructor for direct instantiation; resolves the secret from
     * system property/environment on use.
     */
    public PolicySnapshotVerifier() {
        this(null);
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

        String canonicalManifest;
        try {
            canonicalManifest = PolicyCrypto.canonicalJson(release.getManifestJson());
        } catch (RuntimeException e) {
            throw new PolicyVerificationException("Policy manifest is not valid JSON", e);
        }

        String secret = requireSigningSecret();
        verifySignatureOrThrow(canonicalManifest, release.getManifestSignature(), secret);

        JsonNode manifest = parseManifest(canonicalManifest);
        String manifestReleaseNo = requiredText(manifest, "releaseNo");
        if (!Objects.equals(release.getReleaseNo(), manifestReleaseNo)) {
            throw new PolicyVerificationException("Policy manifest releaseNo does not match release");
        }

        JsonNode scope = manifest.get("scope");
        if (scope == null || !scope.isObject()) {
            throw new PolicyVerificationException("Policy manifest scope is missing");
        }
        verifyScope(scope, release);

        String manifestContentHash = requiredText(manifest, "contentHash");
        if (!Objects.equals(release.getContentHash(), manifestContentHash)) {
            throw new PolicyVerificationException("Policy manifest contentHash does not match release");
        }
        JsonNode contentNode = manifest.get("content");
        if (contentNode == null || contentNode.isNull()) {
            throw new PolicyVerificationException("Policy manifest content is missing");
        }
        String manifestContentComputed = PolicyCrypto.sha256Hex(PolicyCrypto.canonicalJson(contentNode));
        if (!manifestContentHash.equals(manifestContentComputed)) {
            throw new PolicyVerificationException("Policy manifest content hash mismatch");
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

        LocalDateTime manifestExpiresAt = requiredDateTime(manifest, "expiresAt");
        if (!now.isBefore(manifestExpiresAt)) {
            throw new PolicyVerificationException(
                    "Policy manifest snapshot expired at " + manifestExpiresAt + ": " + release.getReleaseNo());
        }
        LocalDateTime activatedAt = optionalDateTime(manifest, "activatedAt");
        if (activatedAt == null) {
            activatedAt = release.getActivatedAt();
        }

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
     * Verifies a standalone signed manifest JSON payload (for example a local
     * runtime cache snapshot) without a backing database entity.
     */
    public VerifiedPolicySnapshot verify(String manifestJson, String signature) {
        if (PolicyCrypto.isBlank(manifestJson) || PolicyCrypto.isBlank(signature)) {
            throw new PolicyVerificationException("Policy manifest and signature are required");
        }
        String canonicalManifest;
        try {
            canonicalManifest = PolicyCrypto.canonicalJson(manifestJson);
        } catch (RuntimeException e) {
            throw new PolicyVerificationException("Policy manifest is not valid JSON", e);
        }
        String secret = requireSigningSecret();
        verifySignatureOrThrow(canonicalManifest, signature, secret);

        JsonNode manifest = parseManifest(canonicalManifest);
        String releaseNo = requiredText(manifest, "releaseNo");
        JsonNode scope = manifest.get("scope");
        if (scope == null || !scope.isObject()) {
            throw new PolicyVerificationException("Policy manifest scope is missing");
        }
        String tenantId = requiredText(scope, "tenantId");
        String maisonId = requiredText(scope, "maisonId");
        String marketId = optionalText(scope, "marketId");
        String sellingEntityId = optionalText(scope, "sellingEntityId");

        String contentHash = requiredText(manifest, "contentHash");
        JsonNode contentNode = manifest.get("content");
        if (contentNode == null || contentNode.isNull()) {
            throw new PolicyVerificationException("Policy manifest content is missing");
        }
        String computedHash = PolicyCrypto.sha256Hex(PolicyCrypto.canonicalJson(contentNode));
        if (!contentHash.equals(computedHash)) {
            throw new PolicyVerificationException("Policy manifest content hash mismatch");
        }

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiresAt = requiredDateTime(manifest, "expiresAt");
        if (!now.isBefore(expiresAt)) {
            throw new PolicyVerificationException("Policy snapshot expired at " + expiresAt + ": " + releaseNo);
        }
        LocalDateTime activatedAt = optionalDateTime(manifest, "activatedAt");
        String contentJson = PolicyCrypto.canonicalJson(contentNode);

        return new VerifiedPolicySnapshot(
                releaseNo,
                tenantId,
                maisonId,
                marketId,
                sellingEntityId,
                contentHash,
                contentJson,
                canonicalManifest,
                signature,
                activatedAt,
                expiresAt,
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

    private void verifySignatureOrThrow(String canonicalManifest, String signature, String secret) {
        if (!PolicyCrypto.verify(canonicalManifest, signature, secret, signingPublicKey)) {
            throw new PolicyVerificationException("Invalid policy manifest signature");
        }
    }

    private void verifyScope(JsonNode scope, PolicyRelease release) {
        if (!Objects.equals(release.getTenantId(), optionalText(scope, "tenantId"))) {
            throw new PolicyVerificationException("Policy manifest tenant does not match release scope");
        }
        if (!Objects.equals(release.getMaisonId(), optionalText(scope, "maisonId"))) {
            throw new PolicyVerificationException("Policy manifest maison does not match release scope");
        }
        if (!Objects.equals(release.getMarketId(), optionalText(scope, "marketId"))) {
            throw new PolicyVerificationException("Policy manifest market does not match release scope");
        }
        if (!Objects.equals(release.getSellingEntityId(), optionalText(scope, "sellingEntityId"))) {
            throw new PolicyVerificationException("Policy manifest selling entity does not match release scope");
        }
    }

    private JsonNode parseManifest(String canonicalManifest) {
        try {
            JsonNode manifest = PolicyCrypto.parseJson(canonicalManifest);
            if (!manifest.isObject()) {
                throw new PolicyVerificationException("Policy manifest must be a JSON object");
            }
            return manifest;
        } catch (PolicyVerificationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new PolicyVerificationException("Policy manifest is not valid JSON", e);
        }
    }

    private String requiredText(JsonNode node, String field) {
        String value = optionalText(node, field);
        if (PolicyCrypto.isBlank(value)) {
            throw new PolicyVerificationException("Policy manifest missing required field: " + field);
        }
        return value;
    }

    private String optionalText(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        return value.asText();
    }

    private LocalDateTime requiredDateTime(JsonNode node, String field) {
        LocalDateTime value = optionalDateTime(node, field);
        if (value == null) {
            throw new PolicyVerificationException("Policy manifest missing required timestamp: " + field);
        }
        return value;
    }

    private LocalDateTime optionalDateTime(JsonNode node, String field) {
        String text = optionalText(node, field);
        if (PolicyCrypto.isBlank(text)) {
            return null;
        }
        try {
            return LocalDateTime.parse(text);
        } catch (DateTimeParseException e) {
            try {
                return LocalDateTime.ofInstant(Instant.parse(text), ZoneOffset.UTC);
            } catch (DateTimeParseException ignored) {
                throw new PolicyVerificationException("Invalid manifest timestamp for " + field + ": " + text);
            }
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
