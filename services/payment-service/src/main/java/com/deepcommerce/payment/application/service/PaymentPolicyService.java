package com.deepcommerce.payment.application.service;

import com.deepcommerce.payment.domain.entity.PaymentPolicySnapshot;
import com.deepcommerce.payment.domain.repository.PaymentPolicySnapshotRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Payment-runtime policy gate (P0-17/21). Verifies the signed policy snapshot and pins
 * release/hash on the payment intent; refuses payment when policy is unavailable or the
 * channel/method/amount/currency is not eligible. Offline execution uses a previously
 * verified cached signed snapshot; explicit revocation/expiry fails closed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentPolicyService {

    public record Snapshot(String releaseNo, String tenantId, String maisonId, String marketId,
                           String sellingEntityId, String contentHash, String contentJson,
                           String manifestJson, String manifestSignature, LocalDateTime expiresAt,
                           LocalDateTime verifiedAt, String source) {}

    private static final ObjectMapper CANON = new ObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, true);

    private final PaymentPolicySnapshotRepository snapshotRepository;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    @Value("${ce.management.url:}")
    private String managementUrl;

    @Value("${ce.policy.signing-secret:${CE_POLICY_SIGNING_SECRET:}}")
    private String signingSecret;

    @Value("${ce.policy.offline-cache-enabled:true}")
    private boolean offlineCacheEnabled;

    public Snapshot verifyForPayment(TransactionScope scope, String pinnedReleaseNo, String pinnedVersion,
                                     String channel, String paymentMethod, BigDecimal amount, String currency,
                                     String authorization) {
        if (scope == null || scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Payment policy requires tenant scope");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot pay commercial transactions");
        }
        String maisonId = firstNonBlank(scope.getMaisonId(), scope.getTenantId());
        String marketId = scope.getMarketId();
        String sellingEntityId = scope.getSellingEntityId();
        String scopeKey = scopeKey(scope.getTenantId(), maisonId, marketId, sellingEntityId);
        Snapshot snapshot;
        if (pinnedReleaseNo != null && !pinnedReleaseNo.isBlank() && !"UNRESOLVED".equalsIgnoreCase(pinnedReleaseNo)) {
            snapshot = resolvePinned(scope, scopeKey, pinnedReleaseNo, pinnedVersion, authorization);
        } else {
            snapshot = resolveActive(scope, scopeKey, maisonId, marketId, sellingEntityId, authorization);
        }
        enforceEligibility(snapshot, channel, paymentMethod, amount, currency);
        return snapshot;
    }

    private Snapshot resolveActive(TransactionScope scope, String scopeKey, String maisonId, String marketId,
                                   String sellingEntityId, String authorization) {
        if (managementUrl == null || managementUrl.isBlank()) {
            return cachedOrFail(scopeKey, scope, "Management URL is not configured");
        }
        try {
            String base = managementUrl.replaceAll("/+$", "");
            StringBuilder url = new StringBuilder(base)
                .append("/api/v1/policy-releases/active?tenantId=").append(enc(scope.getTenantId()))
                .append("&maisonId=").append(enc(maisonId));
            if (marketId != null && !marketId.isBlank()) url.append("&marketId=").append(enc(marketId));
            if (sellingEntityId != null && !sellingEntityId.isBlank()) url.append("&sellingEntityId=").append(enc(sellingEntityId));
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url.toString()))
                .timeout(Duration.ofSeconds(3)).header("Accept", "application/json")
                .header("X-CE-Tenant-Id", scope.getTenantId());
            if (authorization != null && !authorization.isBlank()) builder.header("Authorization", authorization);
            HttpResponse<String> response = httpClient.send(builder.GET().build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) {
                throw new DcException(DcErrorCode.FORBIDDEN, "No active trusted policy release for payment scope");
            }
            if (response.statusCode() == 401 || response.statusCode() == 403) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Policy lookup is not authorized for payment scope");
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return cachedOrFail(scopeKey, scope, "Management HTTP " + response.statusCode());
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode data = root.has("data") ? root.path("data") : root;
            Snapshot snapshot = parsePolicyNode(data, scope, "MANAGEMENT", false);
            cache(snapshot, scopeKey);
            return snapshot;
        } catch (DcException e) {
            throw e;
        } catch (Exception e) {
            return cachedOrFail(scopeKey, scope, "Management unavailable: " + e.getClass().getSimpleName());
        }
    }

    private Snapshot resolvePinned(TransactionScope scope, String scopeKey, String releaseNo,
                                   String expectedVersion, String authorization) {
        Optional<PaymentPolicySnapshot> cached = snapshotRepository.findByReleaseNo(releaseNo);
        if (cached.isPresent()) {
            Snapshot snapshot = toSnapshot(cached.get(), "CACHE_PINNED");
            verifySnapshot(snapshot, scope, true);
            if (expectedVersion != null && !expectedVersion.isBlank()
                && !expectedVersion.equals(snapshot.contentHash())) {
                throw new DcException(DcErrorCode.CONFLICT, "Pinned policy version does not match release content");
            }
            return snapshot;
        }
        if (managementUrl == null || managementUrl.isBlank()) {
            throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                "Pinned policy snapshot is not cached and Management is unavailable");
        }
        try {
            String base = managementUrl.replaceAll("/+$", "");
            String url = base + "/api/v1/policy-releases/" + enc(releaseNo)
                + "?tenantId=" + enc(scope.getTenantId()) + "&maisonId=" + enc(firstNonBlank(scope.getMaisonId(), scope.getTenantId()));
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(3)).header("Accept", "application/json")
                .header("X-CE-Tenant-Id", scope.getTenantId());
            if (authorization != null && !authorization.isBlank()) builder.header("Authorization", authorization);
            HttpResponse<String> response = httpClient.send(builder.GET().build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                    "Pinned policy release lookup failed with status " + response.statusCode());
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode data = root.has("data") ? root.path("data") : root;
            Snapshot snapshot = parsePolicyNode(data, scope, "PINNED_MANAGEMENT", true);
            if (expectedVersion != null && !expectedVersion.isBlank()
                && !expectedVersion.equals(snapshot.contentHash())) {
                throw new DcException(DcErrorCode.CONFLICT, "Pinned policy version does not match release content");
            }
            cache(snapshot, scopeKey);
            return snapshot;
        } catch (DcException e) {
            throw e;
        } catch (Exception e) {
            return cachedOrFail(scopeKey, scope, "Pinned policy lookup unavailable: " + e.getClass().getSimpleName());
        }
    }

    private Snapshot cachedOrFail(String scopeKey, TransactionScope scope, String reason) {
        if (offlineCacheEnabled) {
            Optional<PaymentPolicySnapshot> cached = snapshotRepository.findFirstByScopeKeyOrderByVerifiedAtDesc(scopeKey);
            if (cached.isPresent()) {
                Snapshot snapshot = toSnapshot(cached.get(), "CACHE_OFFLINE");
                try {
                    verifySnapshot(snapshot, scope, false);
                    return snapshot;
                } catch (RuntimeException e) {
                    log.warn("Cached payment policy rejected: {}", e.getMessage());
                }
            }
        }
        throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
            "Trusted payment policy snapshot unavailable (" + reason + "); refusing payment");
    }

    private Snapshot parsePolicyNode(JsonNode data, TransactionScope scope, String source, boolean pinned) {
        if (data == null || data.isMissingNode() || data.isNull()) {
            throw new DcException(DcErrorCode.DOWNSTREAM_ERROR, "Policy snapshot response is empty");
        }
        String status = text(data, "status");
        if (!pinned && status != null && !"ACTIVE".equalsIgnoreCase(status)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Active payment policy is not ACTIVE: " + status);
        }
        if ("REVOKED".equalsIgnoreCase(status)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Payment policy release is revoked");
        }
        String releaseNo = requiredText(data, "releaseNo");
        String contentHash = requiredText(data, "contentHash");
        String contentJson = requiredText(data, "contentJson");
        String manifestJson = requiredText(data, "manifestJson");
        String signature = requiredText(data, "manifestSignature");
        JsonNode manifest = parseCanonical(manifestJson);
        verifyManifest(manifest, releaseNo, contentHash, signature, scope, pinned, LocalDateTime.now());
        LocalDateTime expiresAt = requiredDateTime(manifest, "expiresAt");
        return new Snapshot(releaseNo, text(manifest.path("scope"), "tenantId"),
            text(manifest.path("scope"), "maisonId"), text(manifest.path("scope"), "marketId"),
            text(manifest.path("scope"), "sellingEntityId"), contentHash, canonical(contentJson),
            canonical(manifestJson), signature, expiresAt, LocalDateTime.now(), source);
    }

    private void enforceEligibility(Snapshot snapshot, String channel, String paymentMethod,
                                    BigDecimal amount, String currency) {
        JsonNode content = parseCanonical(snapshot.contentJson());
        JsonNode payment = content.path("payment");
        if (!payment.isObject()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Payment policy is missing payment rules");
        }
        String ch = channel == null ? "web" : channel.toLowerCase(Locale.ROOT);
        if (payment.path("channels").isObject()
            && payment.path("channels").has(ch)
            && !payment.path("channels").path(ch).asBoolean(false)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Payment channel " + ch + " is disabled by policy " + snapshot.releaseNo());
        }
        if (payment.path("channels").isObject() && !payment.path("channels").has(ch)
            && "retail".equals(ch)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Payment channel " + ch + " is not enabled by policy " + snapshot.releaseNo());
        }
        List<String> allowedMethods = new ArrayList<>();
        if (payment.path("allowedMethods").isArray()) {
            payment.path("allowedMethods").forEach(n -> allowedMethods.add(n.asText()));
        }
        if (!allowedMethods.isEmpty() && paymentMethod != null
            && allowedMethods.stream().noneMatch(m -> m.equalsIgnoreCase(paymentMethod))) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Payment method " + paymentMethod + " is not allowed by policy " + snapshot.releaseNo());
        }
        if (payment.hasNonNull("maxAmount") && amount != null
            && amount.compareTo(payment.path("maxAmount").decimalValue()) > 0) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Payment amount exceeds policy maximum " + payment.path("maxAmount").asText());
        }
        if (payment.hasNonNull("currency") && currency != null
            && !payment.path("currency").asText().equalsIgnoreCase(currency)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Payment currency " + currency + " does not match policy currency " + payment.path("currency").asText());
        }
    }

    private void verifySnapshot(Snapshot snapshot, TransactionScope scope, boolean pinned) {
        JsonNode manifest = parseCanonical(snapshot.manifestJson());
        verifyManifest(manifest, snapshot.releaseNo(), snapshot.contentHash(),
            snapshot.manifestSignature(), scope, pinned, LocalDateTime.now());
        LocalDateTime expiresAt = requiredDateTime(manifest, "expiresAt");
        if (!LocalDateTime.now().isBefore(expiresAt)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Payment policy snapshot expired: " + snapshot.releaseNo());
        }
    }

    private void verifyManifest(JsonNode manifest, String releaseNo, String contentHash,
                                String signature, TransactionScope scope, boolean pinned, LocalDateTime now) {
        if (signingSecret == null || signingSecret.isBlank()) {
            throw new DcException(DcErrorCode.DOWNSTREAM_ERROR, "Policy signing secret is not configured");
        }
        String canonical = canonical(manifest);
        String expected = hmac(canonical, signingSecret);
        if (!constantEquals(expected, signature == null ? "" : signature.trim().toLowerCase(Locale.ROOT))) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Payment policy snapshot signature is invalid");
        }
        if (!releaseNo.equals(text(manifest, "releaseNo"))) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Payment policy release mismatch");
        }
        if (!contentHash.equals(text(manifest, "contentHash"))) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Payment policy contentHash mismatch");
        }
        JsonNode contentNode = manifest.get("content");
        if (contentNode == null || contentNode.isNull()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Payment policy content is missing");
        }
        String computed = sha256(canonical(contentNode));
        if (!contentHash.equals(computed)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Payment policy content hash mismatch");
        }
        JsonNode scopeNode = manifest.path("scope");
        if (!scope.getTenantId().equals(text(scopeNode, "tenantId"))) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Payment policy tenant does not match caller");
        }
        String maison = firstNonBlank(scope.getMaisonId(), scope.getTenantId());
        if (!maison.equals(text(scopeNode, "maisonId"))) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Payment policy maison does not match caller");
        }
        String expiresText = text(manifest, "expiresAt");
        if (expiresText == null) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Payment policy manifest has no expiry");
        }
        LocalDateTime expiresAt;
        try {
            expiresAt = LocalDateTime.parse(expiresText);
        } catch (Exception e) {
            try {
                expiresAt = java.time.OffsetDateTime.parse(expiresText).toLocalDateTime();
            } catch (Exception ex) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Payment policy manifest expiry is invalid");
            }
        }
        if (!now.isBefore(expiresAt)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Payment policy snapshot expired: " + releaseNo);
        }
    }

    private void cache(Snapshot snapshot, String scopeKey) {
        try {
            PaymentPolicySnapshot entity = snapshotRepository.findByReleaseNo(snapshot.releaseNo())
                .orElseGet(PaymentPolicySnapshot::new);
            entity.setReleaseNo(snapshot.releaseNo());
            entity.setScopeKey(scopeKey);
            entity.setTenantId(snapshot.tenantId());
            entity.setMaisonId(snapshot.maisonId());
            entity.setMarketId(snapshot.marketId());
            entity.setSellingEntityId(snapshot.sellingEntityId());
            entity.setStatus("ACTIVE");
            entity.setContentHash(snapshot.contentHash());
            entity.setContentJson(snapshot.contentJson());
            entity.setManifestJson(snapshot.manifestJson());
            entity.setManifestSignature(snapshot.manifestSignature());
            entity.setExpiresAt(snapshot.expiresAt());
            entity.setVerifiedAt(snapshot.verifiedAt());
            entity.setSource(snapshot.source());
            snapshotRepository.save(entity);
        } catch (Exception e) {
            log.warn("Failed to cache payment policy snapshot: {}", e.getMessage());
        }
    }

    private Snapshot toSnapshot(PaymentPolicySnapshot entity, String source) {
        return new Snapshot(entity.getReleaseNo(), entity.getTenantId(), entity.getMaisonId(),
            entity.getMarketId(), entity.getSellingEntityId(), entity.getContentHash(), entity.getContentJson(),
            entity.getManifestJson(), entity.getManifestSignature(), entity.getExpiresAt(),
            entity.getVerifiedAt(), source);
    }

    private JsonNode parseCanonical(String json) {
        try {
            return CANON.readTree(canonical(json));
        } catch (Exception e) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Policy JSON is invalid");
        }
    }

    private static String canonical(String json) {
        try {
            return CANON.writeValueAsString(canonicalNode(CANON.readTree(json)));
        } catch (Exception e) {
            throw new IllegalArgumentException("Unable to canonicalize policy JSON", e);
        }
    }

    private static String canonical(JsonNode node) {
        try {
            return CANON.writeValueAsString(canonicalNode(node));
        } catch (Exception e) {
            throw new IllegalArgumentException("Unable to canonicalize policy JSON", e);
        }
    }

    private static Object canonicalNode(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) return null;
        if (node.isObject()) {
            Map<String, Object> sorted = new TreeMap<>();
            var fields = node.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                sorted.put(entry.getKey(), canonicalNode(entry.getValue()));
            }
            return sorted;
        }
        if (node.isArray()) {
            List<Object> list = new ArrayList<>();
            for (JsonNode element : node) list.add(canonicalNode(element));
            return list;
        }
        if (node.isTextual()) return node.textValue();
        if (node.isBoolean()) return node.booleanValue();
        if (node.isNumber()) return node.numberValue();
        return node.asText();
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String hmac(String message, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC unavailable", e);
        }
    }

    private static boolean constantEquals(String left, String right) {
        return MessageDigest.isEqual(left.getBytes(StandardCharsets.UTF_8), right.getBytes(StandardCharsets.UTF_8));
    }

    private static String requiredText(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Policy snapshot missing required field: " + field);
        }
        return value;
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) return null;
        String value = node.path(field).asText();
        return value == null || value.isBlank() ? null : value;
    }

    private static LocalDateTime requiredDateTime(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null) throw new DcException(DcErrorCode.FORBIDDEN, "Policy manifest missing timestamp: " + field);
        try {
            return LocalDateTime.parse(value);
        } catch (Exception e) {
            try {
                return java.time.OffsetDateTime.parse(value).toLocalDateTime();
            } catch (Exception ex) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Invalid policy manifest timestamp: " + field);
            }
        }
    }

    private static String scopeKey(String tenant, String maison, String market, String selling) {
        return tenant + "|" + (maison == null ? "" : maison) + "|" + (market == null ? "" : market)
            + "|" + (selling == null ? "" : selling);
    }

    private static String enc(String value) {
        return java.net.URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value.trim();
        return null;
    }
}
