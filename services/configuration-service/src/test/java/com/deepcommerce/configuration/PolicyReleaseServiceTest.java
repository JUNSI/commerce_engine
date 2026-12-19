package com.deepcommerce.configuration;

import com.deepcommerce.configuration.application.service.PolicyReleaseService;
import com.deepcommerce.configuration.application.service.PolicySnapshotVerifier;
import com.deepcommerce.configuration.application.service.PolicyVerificationException;
import com.deepcommerce.configuration.domain.entity.PolicyRelease;
import com.deepcommerce.configuration.domain.entity.PolicyReleaseAudit;
import com.deepcommerce.configuration.domain.repository.PolicyReleaseAuditRepository;
import com.deepcommerce.configuration.domain.repository.PolicyReleaseRepository;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class PolicyReleaseServiceTest {

    @Mock
    private PolicyReleaseRepository releaseRepository;
    @Mock
    private PolicyReleaseAuditRepository auditRepository;

    private final Map<String, PolicyRelease> releases = new LinkedHashMap<>();
    private final List<PolicyReleaseAudit> audits = new ArrayList<>();
    private final AtomicLong ids = new AtomicLong(1);
    private PolicyReleaseService service;

    @BeforeEach
    void setUp() {
        releases.clear();
        audits.clear();
        ids.set(1);

        lenient().when(releaseRepository.save(any(PolicyRelease.class))).thenAnswer(invocation -> {
            PolicyRelease release = invocation.getArgument(0);
            if (release.getId() == null) {
                release.setId(ids.getAndIncrement());
            }
            releases.put(release.getReleaseNo(), release);
            return release;
        });
        lenient().when(releaseRepository.findByReleaseNo(anyString())).thenAnswer(invocation ->
                Optional.ofNullable(releases.get(invocation.getArgument(0))));
        lenient().when(releaseRepository.findByTenantIdAndMaisonIdAndStatus(anyString(), anyString(), anyString()))
                .thenAnswer(invocation -> {
                    String tenantId = invocation.getArgument(0);
                    String maisonId = invocation.getArgument(1);
                    String status = invocation.getArgument(2);
                    return releases.values().stream()
                            .filter(r -> tenantId.equals(r.getTenantId())
                                    && maisonId.equals(r.getMaisonId())
                                    && status.equals(r.getStatus()))
                            .toList();
                });
        lenient().when(releaseRepository.findByTenantIdAndMaisonIdOrderByCreatedAtDesc(anyString(), anyString()))
                .thenAnswer(invocation -> {
                    String tenantId = invocation.getArgument(0);
                    String maisonId = invocation.getArgument(1);
                    return releases.values().stream()
                            .filter(r -> tenantId.equals(r.getTenantId()) && maisonId.equals(r.getMaisonId()))
                            .sorted(Comparator.comparing(PolicyRelease::getCreatedAt).reversed())
                            .toList();
                });
        lenient().when(auditRepository.save(any(PolicyReleaseAudit.class))).thenAnswer(invocation -> {
            PolicyReleaseAudit audit = invocation.getArgument(0);
            if (audit.getId() == null) {
                audit.setId((long) audits.size() + 1);
            }
            audits.add(audit);
            return audit;
        });
        lenient().when(auditRepository.findByReleaseNoOrderByCreatedAtAsc(anyString()))
                .thenAnswer(invocation -> audits.stream()
                        .filter(a -> invocation.getArgument(0).equals(a.getReleaseNo()))
                        .toList());

        service = new PolicyReleaseService(releaseRepository, auditRepository);
        service.setSigningSecret("test-secret");
        service.setReleaseTtlHours(24);
    }

    @Test
    void createDraftComputesCanonicalHashAndAudits() {
        PolicyRelease first = service.createDraft(
                "tenant-a", "maison-1", "cn", "se-1", "{\"b\":2,\"a\":1}", "alice");
        PolicyRelease second = service.createDraft(
                "tenant-a", "maison-1", "cn", "se-1", "{ \"a\" : 1, \"b\" : 2 }", "alice");

        assertThat(first.getStatus()).isEqualTo("DRAFT");
        assertThat(first.getReleaseNo()).isNotBlank().isNotEqualTo(second.getReleaseNo());
        assertThat(first.getContentHash())
                .hasSize(64)
                .isEqualTo(second.getContentHash())
                .isEqualTo(service.computeContentHash("{\"a\":1,\"b\":2}"));
        assertThat(audits).anyMatch(a -> "CREATE_DRAFT".equals(a.getAction())
                && first.getReleaseNo().equals(a.getReleaseNo())
                && "alice".equals(a.getActor())
                && first.getContentHash().equals(a.getContentHash()));
    }

    @Test
    void approveRejectsCreatorAndRecordsIndependentApproval() {
        PolicyRelease release = service.createDraft(
                "tenant-a", "maison-1", null, null, "{\"rules\":[]}", "alice");

        assertThatThrownBy(() -> service.approve(release.getReleaseNo(), "alice", "self"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Separation of duties");
        assertThat(releases.get(release.getReleaseNo()).getStatus()).isEqualTo("DRAFT");

        PolicyRelease approved = service.approve(release.getReleaseNo(), "bob", "looks good");
        assertThat(approved.getStatus()).isEqualTo("APPROVED");
        assertThat(approved.getApprovedBy()).isEqualTo("bob");
        assertThat(approved.getApprovedAt()).isNotNull();
        assertThat(audits).anyMatch(a -> "APPROVE".equals(a.getAction())
                && release.getContentHash().equals(a.getContentHash())
                && "bob".equals(a.getActor()));
    }

    @Test
    void validateRejectsMalformedEmptyAndSensitiveContent() {
        PolicyRelease malformed = service.createDraft("t", "m", null, null, "{not-json", "alice");
        PolicyRelease empty = service.createDraft("t", "m", null, null, "{}", "alice");
        PolicyRelease sensitive = service.createDraft(
                "t", "m", null, null, "{\"apiKey\":\"should-not-be-here\"}", "alice");

        assertThatThrownBy(() -> service.validate(malformed.getReleaseNo(), "validator"))
                .isInstanceOf(DcException.class);
        assertThatThrownBy(() -> service.validate(empty.getReleaseNo(), "validator"))
                .isInstanceOf(DcException.class);
        assertThatThrownBy(() -> service.validate(sensitive.getReleaseNo(), "validator"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("apiKey");

        PolicyRelease valid = service.createDraft(
                "t", "m", null, null, "{\"discountLimit\":0.2,\"rules\":[\"r1\"]}", "alice");
        PolicyRelease validated = service.validate(valid.getReleaseNo(), "validator");
        assertThat(validated.getStatus()).isEqualTo("VALIDATED");
        assertThat(validated.getContentHash()).isEqualTo(service.computeContentHash(valid.getContentJson()));
    }

    @Test
    void prepareDetectsContentTampering() {
        PolicyRelease release = service.createDraft(
                "t", "m", null, null, "{\"rules\":[]}", "alice");
        service.validate(release.getReleaseNo(), "validator");

        PolicyRelease stored = releases.get(release.getReleaseNo());
        stored.setContentJson("{\"rules\":[\"tampered\"]}");
        assertThatThrownBy(() -> service.prepare(release.getReleaseNo(), "ops"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("hash mismatch");

        PolicyRelease clean = service.createDraft(
                "t", "m", null, null, "{\"rules\":[]}", "alice");
        service.validate(clean.getReleaseNo(), "validator");
        PolicyRelease prepared = service.prepare(clean.getReleaseNo(), "ops");
        assertThat(prepared.getStatus()).isEqualTo("PREPARED");
    }

    @Test
    void activateSignsManifestExpiresPreviousActiveAndVerifiesSnapshot() {
        PolicyRelease first = readyToActivate("tenant-a", "maison-1", "cn", "se-1", "{\"r\":1}", "alice");
        PolicyRelease activatedFirst = service.activate(first.getReleaseNo(), "operator");
        assertThat(activatedFirst.getStatus()).isEqualTo("ACTIVE");
        assertThat(activatedFirst.getManifestJson()).contains(first.getReleaseNo(), first.getContentHash(), "\"scope\"");
        assertThat(activatedFirst.getManifestSignature()).hasSize(64);
        assertThat(activatedFirst.getExpiresAt()).isAfter(LocalDateTime.now());

        PolicySnapshotVerifier verifier = new PolicySnapshotVerifier("test-secret");
        PolicySnapshotVerifier.VerifiedPolicySnapshot snapshot = verifier.verify(activatedFirst);
        assertThat(snapshot.releaseNo()).isEqualTo(first.getReleaseNo());
        assertThat(snapshot.contentHash()).isEqualTo(first.getContentHash());

        PolicyRelease second = readyToActivate("tenant-a", "maison-1", "cn", "se-1", "{\"r\":2}", "alice");
        PolicyRelease activatedSecond = service.activate(second.getReleaseNo(), "operator");

        PolicyRelease old = releases.get(first.getReleaseNo());
        assertThat(old.getStatus()).isEqualTo("EXPIRED");
        assertThat(old.getRevokedAt()).isNotNull();
        assertThat(activatedSecond.getStatus()).isEqualTo("ACTIVE");
        assertThat(service.findActive("tenant-a", "maison-1", "cn", "se-1"))
                .isPresent()
                .get()
                .extracting(PolicyRelease::getReleaseNo)
                .isEqualTo(second.getReleaseNo());
        assertThat(service.findActive("tenant-b", "maison-1", "cn", "se-1")).isEmpty();
        assertThat(verifier.verify(activatedSecond).releaseNo()).isEqualTo(second.getReleaseNo());
        assertThat(audits).anyMatch(a -> "SUPERSEDE".equals(a.getAction())
                && first.getReleaseNo().equals(a.getReleaseNo()));
    }

    @Test
    void verifierRejectsTamperedExpiredAndRevokedSnapshots() {
        PolicyRelease release = readyToActivate("tenant-a", "maison-1", null, null, "{\"r\":1}", "alice");
        PolicyRelease active = service.activate(release.getReleaseNo(), "operator");
        PolicySnapshotVerifier verifier = new PolicySnapshotVerifier("test-secret");

        PolicyRelease tampered = releases.get(active.getReleaseNo());
        String originalSignature = tampered.getManifestSignature();
        String firstChar = originalSignature.startsWith("0") ? "1" : "0";
        tampered.setManifestSignature(firstChar + originalSignature.substring(1));
        assertThatThrownBy(() -> verifier.verify(tampered))
                .isInstanceOf(PolicyVerificationException.class)
                .hasMessageContaining("signature");
        tampered.setManifestSignature(originalSignature);

        PolicyRelease pastExpiry = readyToActivate("tenant-a", "maison-4", null, null, "{\"r\":4}", "alice");
        assertThatThrownBy(() -> service.activate(pastExpiry.getReleaseNo(), "operator",
                LocalDateTime.now().minusMinutes(1)))
                .isInstanceOf(DcException.class);

        PolicyRelease expired = readyToActivate("tenant-a", "maison-2", null, null, "{\"r\":2}", "alice");
        PolicyRelease activeExpired = service.activate(expired.getReleaseNo(), "operator",
                LocalDateTime.now().plusSeconds(1));
        activeExpired.setExpiresAt(LocalDateTime.now().minusSeconds(1));
        assertThatThrownBy(() -> verifier.verify(activeExpired))
                .isInstanceOf(PolicyVerificationException.class)
                .hasMessageContaining("expired");

        PolicyRelease revoked = readyToActivate("tenant-a", "maison-3", null, null, "{\"r\":3}", "alice");
        PolicyRelease activeRevoked = service.activate(revoked.getReleaseNo(), "operator");
        service.revoke(activeRevoked.getReleaseNo(), "operator");
        assertThat(releases.get(activeRevoked.getReleaseNo()).getStatus()).isEqualTo("REVOKED");
        assertThat(releases.get(activeRevoked.getReleaseNo()).getRevokedAt()).isNotNull();
        assertThatThrownBy(() -> verifier.verify(releases.get(activeRevoked.getReleaseNo())))
                .isInstanceOf(PolicyVerificationException.class)
                .hasMessageContaining("revoked");
    }

    @Test
    void activateFailsClosedWhenSigningSecretMissing() {
        PolicyRelease release = readyToActivate("tenant-a", "maison-1", null, null, "{\"r\":1}", "alice");
        service.setSigningSecret("");

        assertThatThrownBy(() -> service.activate(release.getReleaseNo(), "operator"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("signing secret");
        assertThat(release.getStatus()).isEqualTo("PREPARED");
    }

    @Test
    void rollbackCreatesNewDraftWithParentAndRejectsCrossScope() {
        PolicyRelease target = readyToActivate("tenant-a", "maison-1", "cn", "se-1", "{\"r\":1}", "alice");
        PolicyRelease active = service.activate(target.getReleaseNo(), "operator");

        PolicyRelease rollback = service.rollback(
                "tenant-a", "maison-1", "cn", "se-1", active.getReleaseNo(), "carol");

        assertThat(rollback.getId()).isNotEqualTo(active.getId());
        assertThat(rollback.getReleaseNo()).isNotEqualTo(active.getReleaseNo());
        assertThat(rollback.getStatus()).isEqualTo("DRAFT");
        assertThat(rollback.getParentReleaseId()).isEqualTo(active.getId());
        assertThat(rollback.getContentJson()).isEqualTo(active.getContentJson());
        assertThat(rollback.getContentHash()).isEqualTo(active.getContentHash());
        assertThat(rollback.getCreatedBy()).isEqualTo("carol");
        assertThat(releases.get(active.getReleaseNo()).getStatus()).isEqualTo("ACTIVE");
        assertThat(audits).anyMatch(a -> "ROLLBACK".equals(a.getAction())
                && rollback.getReleaseNo().equals(a.getReleaseNo()));

        assertThatThrownBy(() -> service.rollback(
                "tenant-other", "maison-1", null, null, active.getReleaseNo(), "carol"))
                .isInstanceOf(DcException.class);
    }

    private PolicyRelease readyToActivate(String tenantId, String maisonId, String marketId,
                                          String sellingEntityId, String content, String creator) {
        PolicyRelease release = service.createDraft(tenantId, maisonId, marketId, sellingEntityId, content, creator);
        service.validate(release.getReleaseNo(), "validator");
        service.approve(release.getReleaseNo(), "approver", "approved");
        return service.prepare(release.getReleaseNo(), "operator");
    }
}
