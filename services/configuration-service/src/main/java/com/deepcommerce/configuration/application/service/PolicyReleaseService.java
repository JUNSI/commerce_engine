package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.PolicyRelease;
import com.deepcommerce.configuration.domain.entity.PolicyReleaseAudit;
import com.deepcommerce.configuration.domain.repository.PolicyReleaseAuditRepository;
import com.deepcommerce.configuration.domain.repository.PolicyReleaseRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Management policy release lifecycle (G-E1..G-E3).
 *
 * <p>Draft -> Validate -> Approve -> Prepare -> Activate, with separation of
 * duties, canonical content hashing, immutable signed manifests and
 * single-active-per-scope publication. Rollback creates a new draft derived
 * from the target release so the original release and audit trail remain
 * intact.</p>
 */
@Slf4j
@Service
@Transactional(readOnly = true)
public class PolicyReleaseService {

    private static final String STATUS_DRAFT = "DRAFT";
    private static final String STATUS_VALIDATED = "VALIDATED";
    private static final String STATUS_APPROVED = "APPROVED";
    private static final String STATUS_PREPARED = "PREPARED";
    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String STATUS_EXPIRED = "EXPIRED";
    private static final String STATUS_REVOKED = "REVOKED";

    private static final Set<String> SENSITIVE_FIELD_TOKENS = Set.of(
            "secret", "password", "privatekey", "apikey", "accesskey",
            "credential", "token", "signingkey");

    private final PolicyReleaseRepository releaseRepository;
    private final PolicyReleaseAuditRepository auditRepository;

    @Value("${ce.policy.signing-secret:}")
    private String signingSecret = "";

    @Value("${ce.policy.release-ttl-hours:${ce.policy.ttl-hours:24}}")
    private long releaseTtlHours = 24L;

    public PolicyReleaseService(PolicyReleaseRepository releaseRepository,
                                PolicyReleaseAuditRepository auditRepository) {
        this.releaseRepository = releaseRepository;
        this.auditRepository = auditRepository;
    }

    public void setSigningSecret(String signingSecret) {
        this.signingSecret = signingSecret;
    }

    public void setReleaseTtlHours(long releaseTtlHours) {
        this.releaseTtlHours = releaseTtlHours;
    }

    @Transactional
    public PolicyRelease createDraft(PolicyScope scope, String contentJson, String actor) {
        if (scope == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "scope is required");
        }
        return createDraft(scope.tenantId(), scope.maisonId(), scope.marketId(), scope.sellingEntityId(),
                contentJson, actor);
    }

    @Transactional
    public PolicyRelease createDraft(String tenantId, String maisonId, String marketId,
                                     String sellingEntityId, String contentJson, String actor) {
        requireScope(tenantId, maisonId);
        requireActor(actor);
        if (PolicyCrypto.isBlank(contentJson)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "contentJson is required");
        }
        PolicyRelease release = new PolicyRelease();
        release.setReleaseNo(generateReleaseNo());
        release.setTenantId(tenantId);
        release.setMaisonId(maisonId);
        release.setMarketId(normalizeOptional(marketId));
        release.setSellingEntityId(normalizeOptional(sellingEntityId));
        release.setStatus(STATUS_DRAFT);
        release.setContentJson(contentJson);
        release.setContentHash(hashLenient(contentJson));
        release.setManifestJson("");
        release.setManifestSignature("");
        release.setCreatedBy(actor);
        release.setCreatedAt(LocalDateTime.now());
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "CREATE_DRAFT", actor, "Draft created", saved.getContentHash());
        return saved;
    }

    @Transactional
    public PolicyRelease approve(String releaseNo, String actor, String comment) {
        requireActor(actor);
        PolicyRelease release = findRelease(releaseNo);
        if (Objects.equals(actor, release.getCreatedBy())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                    "Separation of duties violation: policy creator cannot approve their own release");
        }
        String status = release.getStatus();
        if (!STATUS_DRAFT.equals(status) && !"PENDING_APPROVAL".equals(status) && !STATUS_VALIDATED.equals(status)) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Policy release cannot be approved from status " + status);
        }
        release.setStatus(STATUS_APPROVED);
        release.setApprovedBy(actor);
        release.setApprovedAt(LocalDateTime.now());
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "APPROVE", actor, comment, saved.getContentHash());
        return saved;
    }

    @Transactional
    public PolicyRelease validate(String releaseNo, String actor) {
        requireActor(actor);
        PolicyRelease release = findRelease(releaseNo);
        if (!STATUS_DRAFT.equals(release.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Policy release cannot be validated from status " + release.getStatus());
        }
        validatePolicyContent(release.getContentJson());
        String computedHash = PolicyCrypto.contentHash(release.getContentJson());
        release.setContentHash(computedHash);
        release.setStatus(STATUS_VALIDATED);
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "VALIDATE", actor, "Policy content validated", computedHash);
        return saved;
    }

    @Transactional
    public PolicyRelease prepare(String releaseNo, String actor) {
        requireActor(actor);
        PolicyRelease release = findRelease(releaseNo);
        if (!STATUS_VALIDATED.equals(release.getStatus()) && !STATUS_APPROVED.equals(release.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Policy release cannot be prepared from status " + release.getStatus());
        }
        String computedHash;
        try {
            validatePolicyContent(release.getContentJson());
            computedHash = PolicyCrypto.contentHash(release.getContentJson());
        } catch (DcException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Policy content is invalid: " + e.getMessage());
        }
        if (!Objects.equals(computedHash, release.getContentHash())) {
            throw new DcException(DcErrorCode.CONFLICT,
                    "Policy content hash mismatch: content changed after it was hashed");
        }
        release.setStatus(STATUS_PREPARED);
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "PREPARE", actor, "Policy release prepared for activation", computedHash);
        return saved;
    }

    @Transactional
    public PolicyRelease activate(String releaseNo, String actor) {
        return activate(releaseNo, actor, null);
    }

    @Transactional
    public PolicyRelease activate(String releaseNo, String actor, LocalDateTime requestedExpiresAt) {
        requireActor(actor);
        PolicyRelease release = findRelease(releaseNo);
        LocalDateTime now = LocalDateTime.now();

        if (STATUS_ACTIVE.equals(release.getStatus())) {
            if (release.getRevokedAt() != null) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Policy release is revoked");
            }
            if (release.getExpiresAt() != null && !now.isBefore(release.getExpiresAt())) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Policy release has expired");
            }
            return release;
        }
        if (!STATUS_PREPARED.equals(release.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Policy release must be PREPARED before activation, current status " + release.getStatus());
        }

        String secret = requireSigningSecret();
        String computedHash;
        try {
            computedHash = PolicyCrypto.contentHash(release.getContentJson());
        } catch (RuntimeException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Policy content is not valid JSON");
        }
        if (!Objects.equals(computedHash, release.getContentHash())) {
            throw new DcException(DcErrorCode.CONFLICT,
                    "Policy content hash mismatch: content changed after preparation");
        }

        LocalDateTime expiresAt = requestedExpiresAt != null
                ? requestedExpiresAt
                : now.plusHours(effectiveTtlHours());
        if (!expiresAt.isAfter(now)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Policy release expiresAt must be in the future");
        }

        // Supersede any currently active release in exactly the same scope.
        List<PolicyRelease> activeReleases = releaseRepository.findByTenantIdAndMaisonIdAndStatus(
                release.getTenantId(), release.getMaisonId(), STATUS_ACTIVE);
        if (activeReleases != null) {
            for (PolicyRelease other : activeReleases) {
                if (other == null || sameRelease(other, release) || !sameScope(other, release)) {
                    continue;
                }
                other.setStatus(STATUS_EXPIRED);
                other.setRevokedAt(now);
                persist(other);
                audit(other.getReleaseNo(), "SUPERSEDE", actor,
                        "Superseded by " + release.getReleaseNo(), other.getContentHash());
            }
        }

        String manifestJson = buildManifestJson(release, now, expiresAt);
        String signature = PolicyCrypto.hmacSha256Hex(manifestJson, secret);

        release.setStatus(STATUS_ACTIVE);
        release.setActivatedAt(now);
        release.setExpiresAt(expiresAt);
        release.setRevokedAt(null);
        release.setManifestJson(manifestJson);
        release.setManifestSignature(signature);
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "ACTIVATE", actor, "Signed manifest activated", saved.getContentHash());
        return saved;
    }

    @Transactional
    public PolicyRelease revoke(String releaseNo, String actor) {
        requireActor(actor);
        PolicyRelease release = findRelease(releaseNo);
        if (STATUS_REVOKED.equals(release.getStatus()) && release.getRevokedAt() != null) {
            return release;
        }
        release.setStatus(STATUS_REVOKED);
        release.setRevokedAt(LocalDateTime.now());
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "REVOKE", actor, "Policy release revoked", saved.getContentHash());
        return saved;
    }

    @Transactional
    public PolicyRelease rollback(PolicyScope scope, String targetReleaseNo, String actor) {
        if (scope == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "scope is required");
        }
        return rollback(scope.tenantId(), scope.maisonId(), scope.marketId(), scope.sellingEntityId(),
                targetReleaseNo, actor);
    }

    @Transactional
    public PolicyRelease rollback(String scopeKey, String targetReleaseNo, String actor) {
        PolicyScope scope;
        try {
            scope = PolicyScope.parse(scopeKey);
        } catch (IllegalArgumentException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, e.getMessage());
        }
        return rollback(scope, targetReleaseNo, actor);
    }

    @Transactional
    public PolicyRelease rollback(String tenantId, String maisonId, String marketId,
                                  String sellingEntityId, String targetReleaseNo, String actor) {
        requireActor(actor);
        requireScope(tenantId, maisonId);
        PolicyRelease target = findRelease(targetReleaseNo);
        if (!Objects.equals(target.getTenantId(), tenantId) || !Objects.equals(target.getMaisonId(), maisonId)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Target policy release is outside the requested scope");
        }
        if (!PolicyCrypto.isBlank(marketId) && !Objects.equals(target.getMarketId(), marketId)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Target policy release is outside the requested scope");
        }
        if (!PolicyCrypto.isBlank(sellingEntityId) && !Objects.equals(target.getSellingEntityId(), sellingEntityId)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Target policy release is outside the requested scope");
        }
        return createRollbackDraft(target, actor);
    }

    @Transactional
    public PolicyRelease rollback(String tenantId, String maisonId, String targetReleaseNo, String actor) {
        requireActor(actor);
        requireScope(tenantId, maisonId);
        PolicyRelease target = findRelease(targetReleaseNo);
        return rollback(tenantId, maisonId, target.getMarketId(), target.getSellingEntityId(), targetReleaseNo, actor);
    }

    @Transactional
    public PolicyRelease rollback(String targetReleaseNo, String actor) {
        requireActor(actor);
        PolicyRelease target = findRelease(targetReleaseNo);
        return createRollbackDraft(target, actor);
    }

    private PolicyRelease createRollbackDraft(PolicyRelease target, String actor) {
        PolicyRelease draft = new PolicyRelease();
        draft.setReleaseNo(generateReleaseNo());
        draft.setTenantId(target.getTenantId());
        draft.setMaisonId(target.getMaisonId());
        draft.setMarketId(target.getMarketId());
        draft.setSellingEntityId(target.getSellingEntityId());
        draft.setStatus(STATUS_DRAFT);
        draft.setContentJson(target.getContentJson());
        draft.setContentHash(target.getContentHash() != null
                ? target.getContentHash()
                : hashLenient(target.getContentJson()));
        draft.setManifestJson("");
        draft.setManifestSignature("");
        draft.setParentReleaseId(target.getId());
        draft.setCreatedBy(actor);
        draft.setCreatedAt(LocalDateTime.now());
        PolicyRelease saved = persist(draft);
        audit(saved.getReleaseNo(), "ROLLBACK", actor,
                "Rollback draft derived from " + target.getReleaseNo(), saved.getContentHash());
        return saved;
    }

    public List<PolicyRelease> list(String tenantId, String maisonId) {
        requireScope(tenantId, maisonId);
        List<PolicyRelease> releases =
                releaseRepository.findByTenantIdAndMaisonIdOrderByCreatedAtDesc(tenantId, maisonId);
        return releases == null ? List.of() : releases;
    }

    public List<PolicyRelease> listReleases(String tenantId, String maisonId) {
        return list(tenantId, maisonId);
    }

    public Optional<PolicyRelease> findActive(String tenantId, String maisonId,
                                              String marketId, String sellingEntityId) {
        requireScope(tenantId, maisonId);
        String normalizedMarket = normalizeOptional(marketId);
        String normalizedSellingEntity = normalizeOptional(sellingEntityId);
        List<PolicyRelease> active = releaseRepository.findByTenantIdAndMaisonIdAndStatus(
                tenantId, maisonId, STATUS_ACTIVE);
        if (active == null || active.isEmpty()) {
            return Optional.empty();
        }
        LocalDateTime now = LocalDateTime.now();
        List<PolicyRelease> candidates = new ArrayList<>();
        for (PolicyRelease release : active) {
            if (release == null || !STATUS_ACTIVE.equals(release.getStatus()) || release.getRevokedAt() != null) {
                continue;
            }
            if (release.getExpiresAt() != null && !now.isBefore(release.getExpiresAt())) {
                continue;
            }
            candidates.add(release);
        }
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        List<PolicyRelease> exact = candidates.stream()
                .filter(release -> Objects.equals(release.getMarketId(), normalizedMarket)
                        && Objects.equals(release.getSellingEntityId(), normalizedSellingEntity))
                .toList();
        List<PolicyRelease> matched = exact;
        if (matched.isEmpty()) {
            matched = candidates.stream()
                    .filter(release -> normalizedMarket == null
                            || Objects.equals(release.getMarketId(), normalizedMarket))
                    .filter(release -> normalizedSellingEntity == null
                            || Objects.equals(release.getSellingEntityId(), normalizedSellingEntity))
                    .toList();
        }
        return matched.stream().max(Comparator.comparing(
                release -> release.getActivatedAt() == null ? LocalDateTime.MIN : release.getActivatedAt()));
    }

    public PolicyRelease getActive(String tenantId, String maisonId, String marketId, String sellingEntityId) {
        return findActive(tenantId, maisonId, marketId, sellingEntityId)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                        "No active policy release for requested scope"));
    }

    public PolicyRelease getRelease(String releaseNo) {
        return findRelease(releaseNo);
    }

    public PolicyRelease getRelease(String releaseNo, String tenantId, String maisonId) {
        PolicyRelease release = findRelease(releaseNo);
        if (!PolicyCrypto.isBlank(tenantId) && !Objects.equals(release.getTenantId(), tenantId)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Policy release belongs to a different tenant");
        }
        if (!PolicyCrypto.isBlank(maisonId) && !Objects.equals(release.getMaisonId(), maisonId)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Policy release belongs to a different maison");
        }
        return release;
    }

    public List<PolicyReleaseAudit> getAuditTrail(String releaseNo) {
        findRelease(releaseNo);
        List<PolicyReleaseAudit> audits = auditRepository.findByReleaseNoOrderByCreatedAtAsc(releaseNo);
        return audits == null ? List.of() : audits;
    }

    public PolicySnapshotVerifier.VerifiedPolicySnapshot verifyRelease(String releaseNo) {
        PolicyRelease release = findRelease(releaseNo);
        return new PolicySnapshotVerifier(resolveSigningSecret()).verify(release);
    }

    public PolicySnapshotVerifier.VerifiedPolicySnapshot verifyRelease(String releaseNo,
                                                                       String tenantId, String maisonId) {
        PolicyRelease release = getRelease(releaseNo, tenantId, maisonId);
        return new PolicySnapshotVerifier(resolveSigningSecret()).verify(release);
    }

    public String computeContentHash(String contentJson) {
        return PolicyCrypto.contentHash(contentJson);
    }

    private PolicyRelease findRelease(String releaseNo) {
        if (PolicyCrypto.isBlank(releaseNo)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "releaseNo is required");
        }
        Optional<PolicyRelease> found = releaseRepository.findByReleaseNo(releaseNo);
        if (found == null || found.isEmpty()) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Policy release not found: " + releaseNo);
        }
        return found.get();
    }

    private void validatePolicyContent(String contentJson) {
        if (PolicyCrypto.isBlank(contentJson)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Policy content must not be empty");
        }
        JsonNode root;
        try {
            root = PolicyCrypto.parseJson(contentJson);
        } catch (IllegalArgumentException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Policy content is not valid JSON: " + e.getMessage());
        }
        if (!root.isObject()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Policy content must be a JSON object");
        }
        if (root.size() == 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Policy content must not be empty");
        }
        Iterator<String> fieldNames = root.fieldNames();
        while (fieldNames.hasNext()) {
            String field = fieldNames.next();
            String normalized = field.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
            for (String token : SENSITIVE_FIELD_TOKENS) {
                if (normalized.contains(token)) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                            "Policy content contains disallowed sensitive top-level field: " + field);
                }
            }
        }
    }

    private String buildManifestJson(PolicyRelease release, LocalDateTime activatedAt, LocalDateTime expiresAt) {
        Map<String, Object> manifest = new TreeMap<>();
        manifest.put("releaseNo", release.getReleaseNo());
        manifest.put("contentHash", release.getContentHash());
        manifest.put("content", PolicyCrypto.parseJson(release.getContentJson()));
        manifest.put("activatedAt", activatedAt.toString());
        manifest.put("expiresAt", expiresAt.toString());
        Map<String, Object> scope = new TreeMap<>();
        scope.put("tenantId", release.getTenantId());
        scope.put("maisonId", release.getMaisonId());
        scope.put("marketId", release.getMarketId());
        scope.put("sellingEntityId", release.getSellingEntityId());
        manifest.put("scope", scope);
        return PolicyCrypto.canonicalJsonObject(manifest);
    }

    private String hashLenient(String contentJson) {
        try {
            return PolicyCrypto.contentHash(contentJson);
        } catch (RuntimeException e) {
            return PolicyCrypto.sha256Hex(contentJson == null ? "" : contentJson);
        }
    }

    private PolicyRelease persist(PolicyRelease release) {
        PolicyRelease saved = releaseRepository.save(release);
        return saved != null ? saved : release;
    }

    private void audit(String releaseNo, String action, String actor, String comment, String contentHash) {
        PolicyReleaseAudit audit = new PolicyReleaseAudit();
        audit.setReleaseNo(releaseNo);
        audit.setAction(action);
        audit.setActor(actor);
        audit.setComment(comment);
        audit.setContentHash(contentHash);
        audit.setCreatedAt(LocalDateTime.now());
        auditRepository.save(audit);
    }

    private void requireScope(String tenantId, String maisonId) {
        if (PolicyCrypto.isBlank(tenantId)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "tenantId is required");
        }
        if (PolicyCrypto.isBlank(maisonId)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "maisonId is required");
        }
    }

    private void requireActor(String actor) {
        if (PolicyCrypto.isBlank(actor)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "actor is required");
        }
    }

    private String normalizeOptional(String value) {
        return PolicyCrypto.isBlank(value) ? null : value;
    }

    private boolean sameRelease(PolicyRelease left, PolicyRelease right) {
        if (left == right) {
            return true;
        }
        if (left.getReleaseNo() != null && left.getReleaseNo().equals(right.getReleaseNo())) {
            return true;
        }
        return left.getId() != null && left.getId().equals(right.getId());
    }

    private boolean sameScope(PolicyRelease left, PolicyRelease right) {
        return Objects.equals(left.getTenantId(), right.getTenantId())
                && Objects.equals(left.getMaisonId(), right.getMaisonId())
                && Objects.equals(left.getMarketId(), right.getMarketId())
                && Objects.equals(left.getSellingEntityId(), right.getSellingEntityId());
    }

    private long effectiveTtlHours() {
        return releaseTtlHours > 0 ? releaseTtlHours : 24L;
    }

    private String requireSigningSecret() {
        String secret = resolveSigningSecret();
        if (PolicyCrypto.isBlank(secret)) {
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

    private String generateReleaseNo() {
        return "REL" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
    }
}
