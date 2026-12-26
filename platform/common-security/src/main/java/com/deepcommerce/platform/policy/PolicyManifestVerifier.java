package com.deepcommerce.platform.policy;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Objects;

/**
 * Single authoritative verification path for signed policy manifests.
 * Active snapshot verification enforces expiry; pinned historical quotes/orders
 * only require a valid signature, content hash and matching scope so old
 * transactions remain verifiable after a release TTL expires or rolls back.
 */
public final class PolicyManifestVerifier {

    private PolicyManifestVerifier() {
    }

    public static final class PolicyManifestException extends RuntimeException {
        public PolicyManifestException(String message) {
            super(message);
        }
    }

    public record VerifiedManifest(
            JsonNode manifest,
            String releaseNo,
            String contentHash,
            String contentJson,
            String tenantId,
            String maisonId,
            String marketId,
            String sellingEntityId,
            LocalDateTime activatedAt,
            LocalDateTime expiresAt) {
    }

    public static VerifiedManifest verify(
            String manifestJson,
            String expectedReleaseNo,
            String expectedContentHash,
            String signature,
            String expectedTenantId,
            String expectedMaisonId,
            String expectedMarketId,
            String expectedSellingEntityId,
            boolean requireActive,
            LocalDateTime now,
            String hmacSecret,
            String publicKey) {
        if (PolicyCrypto.isBlank(manifestJson) || PolicyCrypto.isBlank(signature)) {
            throw new PolicyManifestException("Policy snapshot signature or manifest is missing");
        }
        String canonical;
        JsonNode manifest;
        try {
            canonical = PolicyCrypto.canonicalJson(manifestJson);
            manifest = PolicyCrypto.parseJson(canonical);
        } catch (RuntimeException e) {
            throw new PolicyManifestException("Policy manifest is not valid JSON");
        }
        if (!manifest.isObject()) {
            throw new PolicyManifestException("Policy manifest must be a JSON object");
        }
        if (!PolicyCrypto.verify(canonical, signature, hmacSecret, publicKey)) {
            throw new PolicyManifestException("Policy snapshot signature is invalid");
        }
        String manifestRelease = text(manifest, "releaseNo");
        if (!Objects.equals(expectedReleaseNo, manifestRelease)) {
            throw new PolicyManifestException("Policy snapshot releaseNo mismatch");
        }
        String manifestHash = text(manifest, "contentHash");
        if (!Objects.equals(expectedContentHash, manifestHash)) {
            throw new PolicyManifestException("Policy snapshot contentHash mismatch");
        }
        JsonNode contentNode = manifest.get("content");
        if (contentNode == null || contentNode.isNull()) {
            throw new PolicyManifestException("Policy manifest content is missing");
        }
        String contentJson = PolicyCrypto.canonicalJson(contentNode);
        String computed = PolicyCrypto.sha256Hex(contentJson);
        if (!Objects.equals(expectedContentHash, computed)) {
            throw new PolicyManifestException("Policy manifest content hash mismatch");
        }
        JsonNode scope = manifest.path("scope");
        String tenant = text(scope, "tenantId");
        String maison = text(scope, "maisonId");
        if (!Objects.equals(expectedTenantId, tenant)) {
            throw new PolicyManifestException("Policy snapshot tenant does not match caller scope");
        }
        if (!Objects.equals(expectedMaisonId, maison)) {
            throw new PolicyManifestException("Policy snapshot maison does not match caller scope");
        }
        String market = text(scope, "marketId");
        if (expectedMarketId != null && !expectedMarketId.isBlank()
            && market != null && !market.isBlank() && !expectedMarketId.equals(market)) {
            throw new PolicyManifestException("Policy snapshot market does not match caller scope");
        }
        String selling = text(scope, "sellingEntityId");
        if (expectedSellingEntityId != null && !expectedSellingEntityId.isBlank()
            && selling != null && !selling.isBlank() && !expectedSellingEntityId.equals(selling)) {
            throw new PolicyManifestException("Policy snapshot selling entity does not match caller scope");
        }
        LocalDateTime expiresAt = parseDateTime(text(manifest, "expiresAt"), "expiresAt");
        if (expiresAt == null && requireActive) {
            throw new PolicyManifestException("Policy manifest has no expiry");
        }
        if (requireActive && expiresAt != null && now != null && !now.isBefore(expiresAt)) {
            throw new PolicyManifestException("Policy snapshot has expired");
        }
        LocalDateTime activatedAt = parseDateTime(text(manifest, "activatedAt"), "activatedAt");
        return new VerifiedManifest(manifest, manifestRelease, expectedContentHash, contentJson,
            tenant, maison, market, selling, activatedAt, expiresAt);
    }

    public static LocalDateTime parseDateTime(String value, String field) {
        if (PolicyCrypto.isBlank(value)) {
            return null;
        }
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException e) {
            try {
                return OffsetDateTime.parse(value).toLocalDateTime();
            } catch (DateTimeParseException ignored) {
                try {
                    return LocalDateTime.ofInstant(Instant.parse(value), ZoneOffset.UTC);
                } catch (DateTimeParseException ex) {
                    throw new PolicyManifestException("Invalid policy manifest timestamp for " + field + ": " + value);
                }
            }
        }
    }

    public static String text(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) {
            return null;
        }
        String value = node.path(field).asText();
        return value == null || value.isBlank() ? null : value;
    }
}
