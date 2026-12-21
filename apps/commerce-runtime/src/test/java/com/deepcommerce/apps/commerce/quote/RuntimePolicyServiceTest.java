package com.deepcommerce.apps.commerce.quote;

import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RuntimePolicyServiceTest {

    @Mock RuntimePolicySnapshotRepository repository;
    RuntimePolicyService service;
    private final TransactionScope scope = TransactionScope.builder()
        .tenantId("maison-a").maisonId("maison-a").marketId("cn").sellingEntityId("SE-1").build();

    @BeforeEach
    void setUp() {
        lenient().when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        service = new RuntimePolicyService(repository, new ObjectMapper());
        ReflectionTestUtils.setField(service, "signingSecret", "policy-secret");
        ReflectionTestUtils.setField(service, "managementUrl", "");
        ReflectionTestUtils.setField(service, "offlineCacheEnabled", true);
    }

    private String[] signedManifest(String releaseNo, String contentJson, LocalDateTime expiresAt) {
        String contentHash = RuntimePolicyCrypto.sha256Hex(RuntimePolicyCrypto.canonicalJson(contentJson));
        Map<String, Object> manifest = new TreeMap<>();
        manifest.put("releaseNo", releaseNo);
        manifest.put("contentHash", contentHash);
        manifest.put("content", RuntimePolicyCrypto.parse(contentJson));
        manifest.put("activatedAt", LocalDateTime.now().minusMinutes(5).toString());
        manifest.put("expiresAt", expiresAt.toString());
        manifest.put("scope", Map.of("tenantId", "maison-a", "maisonId", "maison-a",
            "marketId", "cn", "sellingEntityId", "SE-1"));
        String manifestJson = RuntimePolicyCrypto.canonicalJson(new ObjectMapper().valueToTree(manifest));
        String signature = RuntimePolicyCrypto.hmacSha256Hex(manifestJson, "policy-secret");
        return new String[]{contentHash, manifestJson, signature};
    }

    @Test
    void failsClosedWithoutTrustedSnapshotInsteadOfUsingDefaults() {
        when(repository.findFirstByScopeKeyOrderByVerifiedAtDesc(any())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.requireActiveSnapshot(scope, "Bearer token"))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("Trusted policy snapshot unavailable");
    }

    @Test
    void usesVerifiedSignedCacheWhenManagementIsOfflineAndRejectsTamperedCache() {
        LocalDateTime expiresAt = LocalDateTime.now().plusHours(2);
        String contentJson = "{\"payment\":{\"allowedMethods\":[\"ALIPAY\"]}}";
        String[] signed = signedManifest("REL-CACHE-1", contentJson, expiresAt);
        RuntimePolicySnapshot cached = new RuntimePolicySnapshot();
        cached.setReleaseNo("REL-CACHE-1");
        cached.setTenantId("maison-a");
        cached.setMaisonId("maison-a");
        cached.setMarketId("cn");
        cached.setSellingEntityId("SE-1");
        cached.setContentHash(signed[0]);
        cached.setContentJson(contentJson);
        cached.setManifestJson(signed[1]);
        cached.setManifestSignature(signed[2]);
        cached.setExpiresAt(expiresAt);
        cached.setVerifiedAt(LocalDateTime.now().minusMinutes(1));
        cached.setStatus("ACTIVE");
        cached.setSource("MANAGEMENT");
        when(repository.findFirstByScopeKeyOrderByVerifiedAtDesc("maison-a|maison-a|cn|SE-1"))
            .thenReturn(Optional.of(cached));

        RuntimePolicyService.Snapshot snapshot = service.requireActiveSnapshot(scope, "Bearer token");
        assertThat(snapshot.releaseNo()).isEqualTo("REL-CACHE-1");
        assertThat(snapshot.source()).isEqualTo("CACHE_OFFLINE");
        assertThat(snapshot.verifiedAt()).isNotNull();

        cached.setManifestSignature("0".repeat(64));
        assertThatThrownBy(() -> service.requireActiveSnapshot(scope, "Bearer token"))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("unavailable");
    }

    @Test
    void pinnedVerificationRejectsUnresolvedAndTamperedSnapshots() {
        LocalDateTime expiresAt = LocalDateTime.now().plusHours(2);
        String contentJson = "{\"payment\":{\"allowedMethods\":[\"ALIPAY\"]}}";
        String[] signed = signedManifest("REL-PIN-1", contentJson, expiresAt);

        assertThatThrownBy(() -> service.verifyPinned(scope, "UNRESOLVED", "h", "{}", "sig"))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("trusted signed policy snapshot");
        assertThat(service.verifyPinned(scope, "REL-PIN-1", signed[0], signed[1], signed[2]).releaseNo())
            .isEqualTo("REL-PIN-1");
        assertThatThrownBy(() -> service.verifyPinned(scope, "REL-PIN-1", signed[0], signed[1], "bad"))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("signature is invalid");
    }

    @Test
    void pinnedVerificationAcceptsExpiredHistoricalSnapshotButActiveRequiresUnexpired() {
        String contentJson = "{\"payment\":{\"allowedMethods\":[\"ALIPAY\"]}}";
        String[] signed = signedManifest("REL-PIN-OLD", contentJson, LocalDateTime.now().minusHours(2));

        RuntimePolicyService.Snapshot pinned = service.verifyPinned(scope, "REL-PIN-OLD",
            signed[0], signed[1], signed[2]);
        assertThat(pinned.releaseNo()).isEqualTo("REL-PIN-OLD");
        assertThat(pinned.contentHash()).isEqualTo(signed[0]);

        RuntimePolicySnapshot cached = new RuntimePolicySnapshot();
        cached.setReleaseNo("REL-PIN-OLD");
        cached.setTenantId("maison-a");
        cached.setMaisonId("maison-a");
        cached.setMarketId("cn");
        cached.setSellingEntityId("SE-1");
        cached.setContentHash(signed[0]);
        cached.setContentJson(contentJson);
        cached.setManifestJson(signed[1]);
        cached.setManifestSignature(signed[2]);
        cached.setExpiresAt(LocalDateTime.now().minusHours(2));
        cached.setVerifiedAt(LocalDateTime.now().minusMinutes(10));
        cached.setStatus("ACTIVE");
        when(repository.findFirstByScopeKeyOrderByVerifiedAtDesc(any())).thenReturn(Optional.of(cached));
        assertThatThrownBy(() -> service.requireActiveSnapshot(scope, "Bearer token"))
            .isInstanceOf(DcException.class);
    }
}
