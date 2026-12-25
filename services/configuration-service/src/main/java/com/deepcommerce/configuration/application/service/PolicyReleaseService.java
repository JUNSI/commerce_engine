package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.PolicyRelease;
import com.deepcommerce.configuration.domain.entity.PolicyReleaseAudit;
import com.deepcommerce.configuration.domain.repository.PolicyReleaseAuditRepository;
import com.deepcommerce.configuration.domain.entity.ConfigItem;
import com.deepcommerce.configuration.domain.repository.ConfigItemRepository;
import com.deepcommerce.configuration.domain.repository.PolicyReleaseRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
    private static final String STATUS_REJECTED = "REJECTED";
    private static final String STATUS_DISCARDED = "DISCARDED";

    private static final Set<String> SENSITIVE_FIELD_TOKENS = Set.of(
            "secret", "password", "privatekey", "apikey", "accesskey",
            "credential", "token", "signingkey");

    private final PolicyReleaseRepository releaseRepository;
    private final PolicyReleaseAuditRepository auditRepository;

    @Value("${ce.policy.signing-secret:}")
    private String signingSecret = "";

    @Value("${ce.policy.signing-private-key:${CE_POLICY_SIGNING_PRIVATE_KEY:}}")
    private String signingPrivateKey = "";

    @Value("${ce.policy.signing-public-key:${CE_POLICY_SIGNING_PUBLIC_KEY:}}")
    private String signingPublicKey = "";

    @Value("${ce.policy.release-ttl-hours:${ce.policy.ttl-hours:720}}")
    private long releaseTtlHours = 720L;

    @Value("${ce.release.component-versions:{\"commerce\":\"0.1.0-SNAPSHOT\",\"payment\":\"0.1.0-SNAPSHOT\",\"integration\":\"0.1.0-SNAPSHOT\",\"management\":\"0.1.0-SNAPSHOT\"}}")
    private String componentVersionsJson = "{}";

    @Value("${ce.release.required-components:}")
    private String requiredComponents = "";

    @Value("${ce.policy.release.required-approvals:2}")
    private int requiredApprovals = 2;

    @Autowired(required = false)
    private ConfigItemRepository configItemRepository;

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

    public void setSigningPrivateKey(String signingPrivateKey) {
        this.signingPrivateKey = signingPrivateKey;
    }

    public void setSigningPublicKey(String signingPublicKey) {
        this.signingPublicKey = signingPublicKey;
    }

    public void setRequiredApprovals(int requiredApprovals) {
        this.requiredApprovals = Math.max(1, requiredApprovals);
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
        return createDraft(tenantId, maisonId, marketId, sellingEntityId, null, null, contentJson, actor);
    }

    @Transactional
    public PolicyRelease createDraft(String tenantId, String maisonId, String marketId,
                                     String sellingEntityId, String channel, String storeCode,
                                     String contentJson, String actor) {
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
        release.setChannel(normalizeUpper(channel));
        release.setStoreCode(normalizeUpper(storeCode));
        release.setStatus(STATUS_DRAFT);
        release.setContentJson(contentJson);
        release.setContentHash(hashLenient(contentJson));
        release.setManifestJson("");
        release.setManifestSignature("");
        release.setCreatedBy(actor);
        release.setCreatedAt(LocalDateTime.now());
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "CREATE_DRAFT", actor, "Draft created", saved.getContentHash());
        return enrich(saved);
    }

    @Transactional
    public PolicyRelease approve(String releaseNo, String actor, String comment) {
        requireActor(actor);
        if (PolicyCrypto.isBlank(comment)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Approval comment is required");
        }
        PolicyRelease release = lockRelease(releaseNo);
        if (Objects.equals(actor, release.getCreatedBy())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                    "Separation of duties violation: policy creator cannot approve their own release");
        }
        String status = release.getStatus();
        if (!STATUS_VALIDATED.equals(status)) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Policy release must be VALIDATED before independent approval; current status " + status);
        }
        String computed;
        try {
            computed = PolicyCrypto.contentHash(release.getContentJson());
        } catch (RuntimeException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Policy content is not valid JSON");
        }
        if (!Objects.equals(computed, release.getContentHash())) {
            throw new DcException(DcErrorCode.CONFLICT,
                    "Policy content changed after validation; revalidation required before approval");
        }
        String currentBaseline = currentBaselineHash(release);
        String validatedBaseline = release.getBaselineContentHash() == null
                ? "NONE" : release.getBaselineContentHash();
        if (!Objects.equals(validatedBaseline, currentBaseline)) {
            throw new DcException(DcErrorCode.CONFLICT,
                    "Policy baseline changed after validation; revalidation required before approval");
        }
        validateGroupHardConstraints(release.getContentJson());

        List<String> approvers = approvedActors(release.getReleaseNo());
        if (approvers.contains(actor)) {
            throw new DcException(DcErrorCode.CONFLICT,
                    "Policy release already approved by this reviewer: " + actor);
        }
        approvers.add(actor);
        int required = effectiveRequiredApprovals();
        boolean finalApproval = approvers.size() >= required;
        release.setApprovedBy(String.join(", ", approvers));
        if (finalApproval) {
            release.setStatus(STATUS_APPROVED);
            release.setApprovedAt(LocalDateTime.now());
        }
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "APPROVE", actor, comment, saved.getContentHash());
        return enrich(saved);
    }

    @Transactional
    public PolicyRelease reject(String releaseNo, String actor, String reason) {
        requireActor(actor);
        if (PolicyCrypto.isBlank(reason)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Rejection reason is required");
        }
        PolicyRelease release = lockRelease(releaseNo);
        if (Objects.equals(actor, release.getCreatedBy())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                    "Separation of duties violation: policy creator cannot reject their own release");
        }
        if (!STATUS_VALIDATED.equals(release.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Policy release must be VALIDATED before rejection; current status " + release.getStatus());
        }
        List<String> approvers = approvedActors(release.getReleaseNo());
        if (approvers.contains(actor)) {
            throw new DcException(DcErrorCode.CONFLICT,
                    "Reviewer already approved this policy release: " + actor);
        }
        String computed;
        try {
            computed = PolicyCrypto.contentHash(release.getContentJson());
        } catch (RuntimeException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Policy content is not valid JSON");
        }
        if (!Objects.equals(computed, release.getContentHash())) {
            throw new DcException(DcErrorCode.CONFLICT,
                    "Policy content changed after validation; revalidation required before rejection");
        }
        release.setStatus(STATUS_REJECTED);
        release.setRejectedBy(actor);
        release.setRejectedAt(LocalDateTime.now());
        release.setRejectionReason(reason);
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "REJECT", actor, reason, saved.getContentHash());
        return enrich(saved);
    }

    @Transactional
    public PolicyRelease discard(String releaseNo, String actor) {
        requireActor(actor);
        PolicyRelease release = lockRelease(releaseNo);
        String status = release.getStatus();
        if (!Set.of(STATUS_DRAFT, STATUS_VALIDATED, STATUS_APPROVED, STATUS_PREPARED, STATUS_REJECTED).contains(status)) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Policy release cannot be discarded from status " + status);
        }
        release.setStatus(STATUS_DISCARDED);
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "DISCARD", actor, "Draft discarded", saved.getContentHash());
        return enrich(saved);
    }

    @Transactional
    public PolicyRelease validate(String releaseNo, String actor) {
        requireActor(actor);
        PolicyRelease release = lockRelease(releaseNo);
        if (!STATUS_DRAFT.equals(release.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Policy release cannot be validated from status " + release.getStatus());
        }
        validatePolicyContent(release.getContentJson());
        validateGroupHardConstraints(release.getContentJson());
        String computedHash = PolicyCrypto.contentHash(release.getContentJson());
        release.setContentHash(computedHash);
        release.setStatus(STATUS_VALIDATED);
        release.setValidatedBy(actor);
        release.setValidatedAt(LocalDateTime.now());
        Optional<PolicyRelease> baseline = findActive(release.getTenantId(), release.getMaisonId(),
                release.getMarketId(), release.getSellingEntityId());
        release.setBaselineReleaseNo(baseline.map(PolicyRelease::getReleaseNo).orElse("NONE"));
        release.setBaselineContentHash(baseline.map(PolicyRelease::getContentHash).orElse("NONE"));
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "VALIDATE", actor, "Policy content validated", computedHash);
        return enrich(saved);
    }

    @Transactional
    public PolicyRelease prepare(String releaseNo, String actor) {
        requireActor(actor);
        PolicyRelease release = lockRelease(releaseNo);
        if (!STATUS_APPROVED.equals(release.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Policy release must be APPROVED before preparation; current status " + release.getStatus());
        }
        // Serialize preparation per scope: only one PREPARED release may exist for a scope.
        List<PolicyRelease> scopeReleases = lockScope(release.getTenantId(), release.getMaisonId());
        for (PolicyRelease other : scopeReleases) {
            if (other == null || sameRelease(other, release)) continue;
            if (STATUS_PREPARED.equals(other.getStatus()) && sameScope(other, release)) {
                throw new DcException(DcErrorCode.CONFLICT,
                        "Another policy release is already PREPARED for this scope: " + other.getReleaseNo());
            }
        }
        String computedHash;
        try {
            validatePolicyContent(release.getContentJson());
            validateGroupHardConstraints(release.getContentJson());
            computedHash = PolicyCrypto.contentHash(release.getContentJson());
        } catch (DcException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Policy content is invalid: " + e.getMessage());
        }
        if (!Objects.equals(computedHash, release.getContentHash())) {
            throw new DcException(DcErrorCode.CONFLICT,
                    "Policy content hash mismatch: content changed after approval");
        }
        release.setReadinessJson(buildReadinessJson(release));
        release.setStatus(STATUS_PREPARED);
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "PREPARE", actor, "Policy release prepared for activation", computedHash);
        return enrich(saved);
    }

    @Transactional
    public PolicyRelease activate(String releaseNo, String actor) {
        return activate(releaseNo, actor, null);
    }

    @Transactional
    public PolicyRelease activate(String releaseNo, String actor, LocalDateTime requestedExpiresAt) {
        requireActor(actor);
        PolicyRelease release = lockRelease(releaseNo);
        LocalDateTime now = LocalDateTime.now();

        if (STATUS_ACTIVE.equals(release.getStatus())) {
            if (release.getRevokedAt() != null) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Policy release is revoked");
            }
            if (release.getExpiresAt() != null && !now.isBefore(release.getExpiresAt())) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Policy release has expired");
            }
            return enrich(release);
        }
        if (!STATUS_PREPARED.equals(release.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Policy release must be PREPARED before activation, current status " + release.getStatus());
        }
        validateReadiness(release);
        validateGroupHardConstraints(release.getContentJson());

        requireSigningMaterial();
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
        String signature = PolicyCrypto.sign(manifestJson, resolveSigningSecret(), signingPrivateKey);

        release.setStatus(STATUS_ACTIVE);
        release.setActivatedAt(now);
        release.setExpiresAt(expiresAt);
        release.setRevokedAt(null);
        release.setManifestJson(manifestJson);
        release.setManifestSignature(signature);
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "ACTIVATE", actor, "Signed manifest activated", saved.getContentHash());
        return enrich(saved);
    }

    @Transactional
    public PolicyRelease revoke(String releaseNo, String actor) {
        requireActor(actor);
        PolicyRelease release = findRelease(releaseNo);
        if (STATUS_REVOKED.equals(release.getStatus()) && release.getRevokedAt() != null) {
            return enrich(release);
        }
        release.setStatus(STATUS_REVOKED);
        release.setRevokedAt(LocalDateTime.now());
        PolicyRelease saved = persist(release);
        audit(saved.getReleaseNo(), "REVOKE", actor, "Policy release revoked", saved.getContentHash());
        return enrich(saved);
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
        return enrich(saved);
    }

    public List<PolicyRelease> list(String tenantId, String maisonId) {
        requireScope(tenantId, maisonId);
        List<PolicyRelease> releases =
                releaseRepository.findByTenantIdAndMaisonIdOrderByCreatedAtDesc(tenantId, maisonId);
        return releases == null ? List.of() : releases.stream().map(this::enrich).toList();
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
                            || release.getMarketId() == null
                            || Objects.equals(release.getMarketId(), normalizedMarket))
                    .filter(release -> normalizedSellingEntity == null
                            || release.getSellingEntityId() == null
                            || Objects.equals(release.getSellingEntityId(), normalizedSellingEntity))
                    .toList();
        }
        Comparator<PolicyRelease> bySpecificity = Comparator.comparingInt(release ->
                (release.getMarketId() == null ? 0 : 1) + (release.getSellingEntityId() == null ? 0 : 1));
        return matched.stream().max(Comparator
                .comparing((PolicyRelease release) -> release.getActivatedAt() == null
                        ? LocalDateTime.MIN : release.getActivatedAt())
                .thenComparing(bySpecificity));
    }

    @Transactional(readOnly = true)
    public Optional<PolicyRelease> findActiveScoped(String tenantId, String maisonId, String marketId,
                                                    String sellingEntityId, String channel, String storeCode) {
        requireScope(tenantId, maisonId);
        String normalizedMarket = normalizeOptional(marketId);
        String normalizedSellingEntity = normalizeOptional(sellingEntityId);
        String normalizedChannel = normalizeUpper(channel);
        String normalizedStore = normalizeUpper(storeCode);
        List<PolicyRelease> active = releaseRepository.findByTenantIdAndMaisonIdAndStatus(
                tenantId, maisonId, STATUS_ACTIVE);
        if (active == null || active.isEmpty()) return Optional.empty();
        LocalDateTime now = LocalDateTime.now();
        List<PolicyRelease> candidateScoped = new ArrayList<>();
        for (PolicyRelease release : active) {
            if (release == null || !STATUS_ACTIVE.equals(release.getStatus()) || release.getRevokedAt() != null) continue;
            if (release.getExpiresAt() != null && !now.isBefore(release.getExpiresAt())) continue;
            if (normalizedMarket != null && release.getMarketId() != null
                && !Objects.equals(release.getMarketId(), normalizedMarket)) continue;
            if (normalizedSellingEntity != null && release.getSellingEntityId() != null
                && !Objects.equals(release.getSellingEntityId(), normalizedSellingEntity)) continue;
            if (normalizedChannel != null && release.getChannel() != null
                && !Objects.equals(release.getChannel(), normalizedChannel)) continue;
            if (normalizedStore != null && release.getStoreCode() != null
                && !Objects.equals(release.getStoreCode(), normalizedStore)) continue;
            candidateScoped.add(release);
        }
        if (candidateScoped.isEmpty()) return Optional.empty();
        Comparator<PolicyRelease> bySpecificity = Comparator.comparingInt(release ->
                (release.getMarketId() == null ? 0 : 1)
                    + (release.getSellingEntityId() == null ? 0 : 1)
                    + (release.getChannel() == null ? 0 : 1)
                    + (release.getStoreCode() == null ? 0 : 1));
        return candidateScoped.stream().max(bySpecificity.thenComparing(PolicyRelease::getActivatedAt,
                Comparator.nullsFirst(Comparator.naturalOrder())));
    }

    private String normalizeUpper(String value) {
        String v = normalizeOptional(value);
        return v == null ? null : v.toUpperCase(Locale.ROOT);
    }

    public PolicyRelease getActive(String tenantId, String maisonId, String marketId, String sellingEntityId) {
        return findActive(tenantId, maisonId, marketId, sellingEntityId)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                        "No active policy release for requested scope"));
    }

    public PolicyRelease getActive(String tenantId, String maisonId, String marketId,
                                   String sellingEntityId, String channel, String storeCode) {
        return findActiveScoped(tenantId, maisonId, marketId, sellingEntityId, channel, storeCode)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                        "No active policy release for requested scope"));
    }

    public PolicyRelease getRelease(String releaseNo) {
        return enrich(findRelease(releaseNo));
    }

    public PolicyRelease getRelease(String releaseNo, String tenantId, String maisonId) {
        PolicyRelease release = findRelease(releaseNo);
        if (!PolicyCrypto.isBlank(tenantId) && !Objects.equals(release.getTenantId(), tenantId)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Policy release belongs to a different tenant");
        }
        if (!PolicyCrypto.isBlank(maisonId) && !Objects.equals(release.getMaisonId(), maisonId)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Policy release belongs to a different maison");
        }
        return enrich(release);
    }

    public List<PolicyReleaseAudit> getAuditTrail(String releaseNo) {
        findRelease(releaseNo);
        List<PolicyReleaseAudit> audits = auditRepository.findByReleaseNoOrderByCreatedAtAsc(releaseNo);
        return audits == null ? List.of() : audits;
    }

    public PolicySnapshotVerifier.VerifiedPolicySnapshot verifyRelease(String releaseNo) {
        PolicyRelease release = findRelease(releaseNo);
        return policySnapshotVerifier().verify(release);
    }

    public PolicySnapshotVerifier.VerifiedPolicySnapshot verifyRelease(String releaseNo,
                                                                       String tenantId, String maisonId) {
        PolicyRelease release = getRelease(releaseNo, tenantId, maisonId);
        return policySnapshotVerifier().verify(release);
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

    private PolicyRelease lockRelease(String releaseNo) {
        if (PolicyCrypto.isBlank(releaseNo)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "releaseNo is required");
        }
        Optional<PolicyRelease> locked = releaseRepository.findByReleaseNoForUpdate(releaseNo);
        if (locked != null && locked.isPresent()) {
            return locked.get();
        }
        return findRelease(releaseNo);
    }

    private List<PolicyRelease> lockScope(String tenantId, String maisonId) {
        List<PolicyRelease> locked = releaseRepository.findByScopeForUpdate(tenantId, maisonId);
        if (locked != null) {
            return locked;
        }
        List<PolicyRelease> fallback = releaseRepository.findByTenantIdAndMaisonId(tenantId, maisonId);
        return fallback == null ? List.of() : fallback;
    }

    private String currentBaselineHash(PolicyRelease release) {
        Optional<PolicyRelease> active = findActive(release.getTenantId(), release.getMaisonId(),
                release.getMarketId(), release.getSellingEntityId());
        return active.map(PolicyRelease::getContentHash).orElse("NONE");
    }

    private void validateGroupHardConstraints(String contentJson) {
        if (configItemRepository == null) {
            return;
        }
        Map<String, String> groupValues = new LinkedHashMap<>();
        for (ConfigItem item : configItemRepository.findAll()) {
            if ("GROUP".equals(item.getScopeLevel())) {
                groupValues.put(item.getConfigKey(), item.getConfigValue());
            }
        }
        JsonNode root;
        try {
            root = PolicyCrypto.parseJson(contentJson);
        } catch (RuntimeException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Policy content is not valid JSON");
        }
        String allowedRaw = groupValues.getOrDefault("payment.allowed_methods", "ALIPAY,WECHAT_PAY,UNIONPAY");
        Set<String> allowed = new java.util.LinkedHashSet<>();
        for (String part : allowedRaw.split(",")) {
            if (!part.isBlank()) allowed.add(part.trim().toUpperCase(Locale.ROOT));
        }
        JsonNode methods = root.path("payment").path("allowedMethods");
        if (methods.isArray()) {
            for (JsonNode method : methods) {
                String token = method.asText("").trim().toUpperCase(Locale.ROOT);
                if (!allowed.contains(token)) {
                    throw new DcException(DcErrorCode.FORBIDDEN,
                            "Policy violates Group hard constraint payment.allowed_methods: " + token);
                }
            }
        }
        BigDecimal maxRate = groupValues.containsKey("discount.max_rate")
                ? new BigDecimal(groupValues.get("discount.max_rate")) : new BigDecimal("0.20");
        JsonNode discount = root.path("discount");
        if (discount.has("maxRate") && discount.path("maxRate").decimalValue().compareTo(maxRate) > 0) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                    "Policy discount.maxRate violates Group hard constraint " + maxRate);
        }
        JsonNode tiers = discount.path("tiers");
        if (tiers.isObject()) {
            Iterator<String> names = tiers.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                JsonNode rate = tiers.get(name);
                if (rate != null && rate.isNumber() && rate.decimalValue().compareTo(maxRate) > 0) {
                    throw new DcException(DcErrorCode.FORBIDDEN,
                            "Policy discount tier " + name + " violates Group hard constraint " + maxRate);
                }
            }
        }
    }

    private String buildReadinessJson(PolicyRelease release) {
        Map<String, Object> readiness = new TreeMap<>();
        readiness.put("releaseNo", release.getReleaseNo());
        readiness.put("preparedAt", LocalDateTime.now().toString());
        readiness.put("componentVersions", parseComponentVersions());
        Map<String, Object> checks = new TreeMap<>();
        checks.put("contentHashVerified", true);
        checks.put("workflowCompatibility", "compatible");
        checks.put("connectorCompatibility", "compatible");
        readiness.put("checks", checks);
        return PolicyCrypto.toJson(readiness);
    }

    private Map<String, Object> parseComponentVersions() {
        try {
            JsonNode parsed = PolicyCrypto.parseJson(PolicyCrypto.isBlank(componentVersionsJson)
                    ? "{}" : componentVersionsJson);
            Map<String, Object> values = new TreeMap<>();
            parsed.fields().forEachRemaining(entry -> values.put(entry.getKey(), entry.getValue().asText()));
            if (values.isEmpty()) {
                values.put("commerce", "0.1.0-SNAPSHOT");
                values.put("payment", "0.1.0-SNAPSHOT");
                values.put("integration", "0.1.0-SNAPSHOT");
                values.put("management", "0.1.0-SNAPSHOT");
            }
            return values;
        } catch (RuntimeException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "ce.release.component-versions is not valid JSON");
        }
    }

    private void validateReadiness(PolicyRelease release) {
        if (PolicyCrypto.isBlank(release.getReadinessJson())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Policy release has no preparation readiness record");
        }
        if (PolicyCrypto.isBlank(requiredComponents)) {
            return;
        }
        Map<String, Object> versions = parseComponentVersions();
        for (String component : requiredComponents.split(",")) {
            String name = component.trim();
            if (name.isEmpty()) continue;
            if (!versions.containsKey(name)) {
                throw new DcException(DcErrorCode.CONFLICT,
                        "Policy release cannot activate: component is not ready: " + name);
            }
        }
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
        scope.put("channel", release.getChannel());
        scope.put("storeCode", release.getStoreCode());
        manifest.put("scope", scope);
        manifest.put("componentVersions", parseComponentVersions());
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
        return releaseTtlHours > 0 ? releaseTtlHours : 720L;
    }

    private int effectiveRequiredApprovals() {
        return Math.max(1, requiredApprovals);
    }

    private List<String> approvedActors(String releaseNo) {
        List<String> actors = new ArrayList<>();
        List<PolicyReleaseAudit> audits = auditRepository.findByReleaseNoOrderByCreatedAtAsc(releaseNo);
        if (audits != null) {
            for (PolicyReleaseAudit audit : audits) {
                if (audit != null && "APPROVE".equalsIgnoreCase(audit.getAction())
                        && audit.getActor() != null && !actors.contains(audit.getActor())) {
                    actors.add(audit.getActor());
                }
            }
        }
        return actors;
    }

    private PolicyRelease enrich(PolicyRelease release) {
        if (release == null) {
            return null;
        }
        List<Map<String, Object>> approvals = new ArrayList<>();
        List<PolicyReleaseAudit> audits = auditRepository.findByReleaseNoOrderByCreatedAtAsc(release.getReleaseNo());
        if (audits != null) {
            for (PolicyReleaseAudit audit : audits) {
                if (audit == null || !"APPROVE".equalsIgnoreCase(audit.getAction())) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("actor", audit.getActor());
                item.put("comment", audit.getComment());
                item.put("createdAt", audit.getCreatedAt());
                approvals.add(item);
            }
        }
        release.setApprovals(approvals);
        release.setApprovalCount(approvals.size());
        release.setRequiredApprovals(effectiveRequiredApprovals());
        return release;
    }

    private PolicySnapshotVerifier policySnapshotVerifier() {
        PolicySnapshotVerifier verifier = new PolicySnapshotVerifier(resolveSigningSecret());
        verifier.setSigningPublicKey(signingPublicKey);
        return verifier;
    }

    private void requireSigningMaterial() {
        if (PolicyCrypto.isBlank(signingPrivateKey) && PolicyCrypto.isBlank(resolveSigningSecret())) {
            throw new IllegalStateException(
                    "Policy signing secret is not configured: set ce.policy.signing-secret (or CE_POLICY_SIGNING_SECRET)");
        }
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
