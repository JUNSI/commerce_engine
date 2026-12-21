package com.deepcommerce.apps.commerce.quote;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.policy.PolicyCrypto;
import com.deepcommerce.platform.policy.PolicyManifestVerifier;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * Resolves and verifies signed active policy snapshots for Commerce operations (P0-17).
 * Fail-closed: no built-in/default policy is substituted. When Management is unreachable,
 * a previously verified cached signed snapshot may be used while still valid; explicit
 * revocation/expiry/denial never uses stale cache. Pinned snapshots on old quotes/orders
 * remain immutable historical facts when new releases publish.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RuntimePolicyService {

    public record Snapshot(String releaseNo, String tenantId, String maisonId, String marketId,
                           String sellingEntityId, String contentHash, String contentJson,
                           String manifestJson, String manifestSignature, LocalDateTime activatedAt,
                           LocalDateTime expiresAt, LocalDateTime verifiedAt, String source) {}

    private final RuntimePolicySnapshotRepository snapshotRepository;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    @Value("${ce.management.url:}")
    private String managementUrl;

    @Value("${ce.policy.signing-secret:${CE_POLICY_SIGNING_SECRET:}}")
    private String signingSecret;

    @Value("${ce.policy.signing-public-key:${CE_POLICY_SIGNING_PUBLIC_KEY:}}")
    private String signingPublicKey = "";

    @Value("${ce.policy.require:true}")
    private boolean requirePolicy;

    @Value("${ce.policy.offline-cache-enabled:true}")
    private boolean offlineCacheEnabled;

    public Snapshot requireActiveSnapshot(TransactionScope scope) {
        String authorization = currentAuthorization();
        return requireActiveSnapshot(scope, authorization);
    }

    public Snapshot requireActiveSnapshot(TransactionScope scope, String authorization) {
        if (scope == null || scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Policy resolution requires a tenant scope");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace has no commercial policy snapshot");
        }
        String maisonId = firstNonBlank(scope.getMaisonId(), scope.getTenantId());
        String marketId = scope.getMarketId();
        String sellingEntityId = scope.getSellingEntityId();
        String scopeKey = scopeKey(scope.getTenantId(), maisonId, marketId, sellingEntityId);
        if (managementUrl == null || managementUrl.isBlank()) {
            return cachedOrFail(scopeKey, scope, "Management URL is not configured");
        }
        try {
            String base = managementUrl.replaceAll("/+$", "");
            StringBuilder url = new StringBuilder(base)
                .append("/api/v1/policy-releases/active?tenantId=").append(enc(scope.getTenantId()))
                .append("&maisonId=").append(enc(maisonId));
            if (marketId != null && !marketId.isBlank()) url.append("&marketId=").append(enc(marketId));
            if (sellingEntityId != null && !sellingEntityId.isBlank()) {
                url.append("&sellingEntityId=").append(enc(sellingEntityId));
            }
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url.toString()))
                .timeout(Duration.ofSeconds(3))
                .header("Accept", "application/json")
                .header("X-CE-Tenant-Id", scope.getTenantId())
                .header(TraceContext.TRACEPARENT_HEADER, TraceContext.traceparent())
                .header(TraceContext.TRACE_ID_HEADER, TraceContext.traceIdHeader());
            if (authorization != null && !authorization.isBlank()) {
                builder.header("Authorization", authorization);
            }
            HttpResponse<String> response = httpClient.send(builder.GET().build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) {
                // Explicit no-active/expired/revoked: never use stale cache.
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "No active trusted policy release for the requested scope");
            }
            if (response.statusCode() == 401 || response.statusCode() == 403) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Policy release lookup is not authorized for the requested scope");
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return cachedOrFail(scopeKey, scope, "Management returned HTTP " + response.statusCode());
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode data = root.has("data") ? root.path("data") : root;
            if (data.isMissingNode() || data.isNull()) {
                return cachedOrFail(scopeKey, scope, "Management returned no policy snapshot");
            }
            Snapshot snapshot = parseAndVerify(data, scope, "MANAGEMENT");
            cache(snapshot, scopeKey, false);
            return snapshot;
        } catch (DcException e) {
            throw e;
        } catch (Exception e) {
            return cachedOrFail(scopeKey, scope, "Management unavailable: " + e.getClass().getSimpleName());
        }
    }

    public Snapshot verifyPinned(TransactionScope scope, String releaseNo, String contentHash,
                                 String manifestJson, String manifestSignature) {
        if (releaseNo == null || releaseNo.isBlank() || releaseNo.equalsIgnoreCase("UNRESOLVED")
            || manifestJson == null || manifestJson.isBlank()
            || manifestSignature == null || manifestSignature.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Quote/order has no trusted signed policy snapshot");
        }
        try {
            JsonNode manifest = RuntimePolicyCrypto.parse(RuntimePolicyCrypto.canonicalJson(manifestJson));
            verifySignatureAndContent(manifest, releaseNo, contentHash, manifestSignature,
                scope, false, LocalDateTime.now());
            String tenant = text(manifest.path("scope"), "tenantId");
            String maison = text(manifest.path("scope"), "maisonId");
            String market = text(manifest.path("scope"), "marketId");
            String selling = text(manifest.path("scope"), "sellingEntityId");
            String content = RuntimePolicyCrypto.canonicalJson(manifest.get("content"));
            LocalDateTime expiresAt = requiredDateTime(manifest, "expiresAt");
            LocalDateTime activatedAt = optionalDateTime(manifest, "activatedAt");
            return new Snapshot(releaseNo, tenant, maison, market, selling, contentHash, content,
                RuntimePolicyCrypto.canonicalJson(manifestJson), manifestSignature,
                activatedAt, expiresAt, LocalDateTime.now(), "PINNED");
        } catch (DcException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Pinned policy snapshot verification failed: " + e.getMessage());
        }
    }

    private Snapshot cachedOrFail(String scopeKey, TransactionScope scope, String reason) {
        if (offlineCacheEnabled) {
            Optional<RuntimePolicySnapshot> cached = snapshotRepository.findFirstByScopeKeyOrderByVerifiedAtDesc(scopeKey);
            if (cached.isPresent()) {
                RuntimePolicySnapshot entity = cached.get();
                try {
                    Snapshot snapshot = toSnapshot(entity, "CACHE_OFFLINE");
                    verifySnapshotRecord(snapshot, scope, true, LocalDateTime.now());
                    return snapshot;
                } catch (RuntimeException e) {
                    log.warn("Cached policy snapshot rejected: {}", e.getMessage());
                }
            }
        }
        throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
            "Trusted policy snapshot unavailable (" + reason + "); refusing to fall back to defaults");
    }

    private Snapshot parseAndVerify(JsonNode data, TransactionScope scope, String source) {
        String status = text(data, "status");
        if (status != null && !"ACTIVE".equalsIgnoreCase(status)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Active policy snapshot is not ACTIVE: " + status);
        }
        if (data.hasNonNull("revokedAt") || data.hasNonNull("revoked_at")) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Active policy snapshot is revoked");
        }
        String releaseNo = requiredText(data, "releaseNo");
        String contentHash = requiredText(data, "contentHash");
        String contentJson = requiredText(data, "contentJson");
        String manifestJson = requiredText(data, "manifestJson");
        String signature = requiredText(data, "manifestSignature");
        JsonNode manifest = RuntimePolicyCrypto.parse(RuntimePolicyCrypto.canonicalJson(manifestJson));
        verifySignatureAndContent(manifest, releaseNo, contentHash, signature, scope, true, LocalDateTime.now());
        LocalDateTime expiresAt = requiredDateTime(manifest, "expiresAt");
        LocalDateTime activatedAt = optionalDateTime(manifest, "activatedAt");
        String tenant = requiredText(manifest.path("scope"), "tenantId");
        String maison = requiredText(manifest.path("scope"), "maisonId");
        String market = text(manifest.path("scope"), "marketId");
        String selling = text(manifest.path("scope"), "sellingEntityId");
        return new Snapshot(releaseNo, tenant, maison, market, selling, contentHash,
            RuntimePolicyCrypto.canonicalJson(contentJson), RuntimePolicyCrypto.canonicalJson(manifestJson),
            signature, activatedAt, expiresAt, LocalDateTime.now(), source);
    }

    private void verifySnapshotRecord(Snapshot snapshot, TransactionScope scope, boolean currentOperation,
                                      LocalDateTime now) {
        JsonNode manifest = RuntimePolicyCrypto.parse(snapshot.manifestJson());
        verifySignatureAndContent(manifest, snapshot.releaseNo(), snapshot.contentHash(),
            snapshot.manifestSignature(), scope, currentOperation, now);
    }

    private void verifySignatureAndContent(JsonNode manifest, String releaseNo, String contentHash,
                                           String signature, TransactionScope scope, boolean requireActive,
                                           LocalDateTime now) {
        boolean hasKey = (signingSecret != null && !signingSecret.isBlank())
            || (signingPublicKey != null && !signingPublicKey.isBlank());
        if (!hasKey) {
            throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                "Policy signing secret is not configured; cannot verify trusted snapshot");
        }
        String canonical = PolicyCrypto.canonicalJson(manifest);
        String expectedMaison = firstNonBlank(scope.getMaisonId(), scope.getTenantId());
        try {
            PolicyManifestVerifier.verify(canonical, releaseNo, contentHash, signature,
                scope.getTenantId(), expectedMaison, scope.getMarketId(), scope.getSellingEntityId(),
                requireActive, now, signingSecret, signingPublicKey);
        } catch (PolicyManifestVerifier.PolicyManifestException e) {
            throw new DcException(DcErrorCode.FORBIDDEN, e.getMessage());
        } catch (RuntimeException e) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Policy snapshot verification failed: " + e.getMessage());
        }
    }

    private void cache(Snapshot snapshot, String scopeKey, boolean revoked) {
        try {
            RuntimePolicySnapshot entity = snapshotRepository.findByReleaseNo(snapshot.releaseNo())
                .orElseGet(RuntimePolicySnapshot::new);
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
            entity.setActivatedAt(snapshot.activatedAt());
            entity.setExpiresAt(snapshot.expiresAt());
            entity.setVerifiedAt(snapshot.verifiedAt());
            entity.setSource(snapshot.source());
            entity.setRevoked(revoked);
            snapshotRepository.save(entity);
        } catch (Exception e) {
            log.warn("Failed to cache verified policy snapshot {}: {}", snapshot.releaseNo(), e.getMessage());
        }
    }

    private Snapshot toSnapshot(RuntimePolicySnapshot entity, String source) {
        return new Snapshot(entity.getReleaseNo(), entity.getTenantId(), entity.getMaisonId(),
            entity.getMarketId(), entity.getSellingEntityId(), entity.getContentHash(), entity.getContentJson(),
            entity.getManifestJson(), entity.getManifestSignature(), entity.getActivatedAt(),
            entity.getExpiresAt(), entity.getVerifiedAt(), source);
    }

    private static String scopeKey(String tenant, String maison, String market, String selling) {
        return tenant + "|" + firstNonBlank(maison, "") + "|" + firstNonBlank(market, "") + "|" + firstNonBlank(selling, "");
    }

    private static String currentAuthorization() {
        try {
            ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs == null) return null;
            HttpServletRequest request = attrs.getRequest();
            return request == null ? null : request.getHeader("Authorization");
        } catch (Exception e) {
            return null;
        }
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
        LocalDateTime value = optionalDateTime(node, field);
        if (value == null) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Policy manifest missing timestamp: " + field);
        }
        return value;
    }

    private static LocalDateTime optionalDateTime(JsonNode node, String field) {
        String raw = text(node, field);
        if (raw == null) return null;
        try {
            return LocalDateTime.parse(raw);
        } catch (DateTimeParseException e) {
            try {
                return java.time.OffsetDateTime.parse(raw).toLocalDateTime();
            } catch (DateTimeParseException ignored) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Invalid policy manifest timestamp for " + field);
            }
        }
    }

    private static String enc(String value) {
        return java.net.URLEncoder.encode(value == null ? "" : value, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }
}
