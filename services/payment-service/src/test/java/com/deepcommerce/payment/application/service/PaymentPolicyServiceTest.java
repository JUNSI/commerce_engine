package com.deepcommerce.payment.application.service;

import com.deepcommerce.payment.domain.entity.PaymentPolicySnapshot;
import com.deepcommerce.payment.domain.repository.PaymentPolicySnapshotRepository;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentPolicyServiceTest {

    private static final ObjectMapper CANON = new ObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, true);
    private static final String SECRET = "payment-policy-secret";

    @Mock PaymentPolicySnapshotRepository repository;
    PaymentPolicyService service;
    private final TransactionScope scope = TransactionScope.builder()
        .tenantId("maison-a").maisonId("maison-a").marketId("cn").sellingEntityId("SE-1").build();

    @BeforeEach
    void setUp() {
        lenient().when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        service = new PaymentPolicyService(repository, new ObjectMapper());
        ReflectionTestUtils.setField(service, "signingSecret", SECRET);
        ReflectionTestUtils.setField(service, "managementUrl", "");
        ReflectionTestUtils.setField(service, "offlineCacheEnabled", true);
    }

    private String canonical(Object value) throws Exception {
        return CANON.writeValueAsString(canonicalValue(value));
    }

    private Object canonicalValue(Object value) throws Exception {
        if (value instanceof JsonNode node) {
            return canonicalValue(CANON.convertValue(node, Object.class));
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            for (Map.Entry<?, ?> e : map.entrySet()) sorted.put(String.valueOf(e.getKey()), canonicalValue(e.getValue()));
            return sorted;
        }
        if (value instanceof List<?> list) {
            List<Object> out = new ArrayList<>();
            for (Object item : list) out.add(canonicalValue(item));
            return out;
        }
        return value;
    }

    private String hmac(String message) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
    }

    private PaymentPolicySnapshot cached(String contentJson) throws Exception {
        return cached(contentJson, LocalDateTime.now().plusHours(2));
    }

    private PaymentPolicySnapshot cached(String contentJson, LocalDateTime expiresAt) throws Exception {
        String canonicalContent = canonical(CANON.readTree(contentJson));
        String contentHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(canonicalContent.getBytes(StandardCharsets.UTF_8)));
        Map<String, Object> manifest = new TreeMap<>();
        manifest.put("releaseNo", "REL-PAY-1");
        manifest.put("contentHash", contentHash);
        manifest.put("content", CANON.readTree(contentJson));
        manifest.put("activatedAt", LocalDateTime.now().minusMinutes(2).toString());
        manifest.put("expiresAt", expiresAt.toString());
        manifest.put("scope", Map.of("tenantId", "maison-a", "maisonId", "maison-a"));
        String manifestJson = canonical(manifest);
        PaymentPolicySnapshot entity = new PaymentPolicySnapshot();
        entity.setReleaseNo("REL-PAY-1");
        entity.setScopeKey("maison-a|maison-a|cn|SE-1");
        entity.setTenantId("maison-a");
        entity.setMaisonId("maison-a");
        entity.setMarketId("cn");
        entity.setSellingEntityId("SE-1");
        entity.setStatus("ACTIVE");
        entity.setContentHash(contentHash);
        entity.setContentJson(contentJson);
        entity.setManifestJson(manifestJson);
        entity.setManifestSignature(hmac(manifestJson));
        entity.setExpiresAt(expiresAt);
        entity.setVerifiedAt(LocalDateTime.now().minusMinutes(1));
        entity.setSource("MANAGEMENT");
        return entity;
    }

    @Test
    void failsClosedWithoutTrustedPolicyAndUsesVerifiedCacheOffline() throws Exception {
        when(repository.findFirstByScopeKeyOrderByVerifiedAtDesc(any())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.verifyForPayment(scope, null, null, "web", "ALIPAY",
            new BigDecimal("100.00"), "CNY", "Bearer token"))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("Trusted payment policy snapshot unavailable");

        PaymentPolicySnapshot snapshot = cached("""
            {"payment":{"allowedMethods":["ALIPAY"],"maxAmount":1000,"currency":"CNY",
             "channels":{"web":true,"retail":false}}}
            """);
        when(repository.findFirstByScopeKeyOrderByVerifiedAtDesc("maison-a|maison-a|cn|SE-1"))
            .thenReturn(Optional.of(snapshot));
        PaymentPolicyService.Snapshot result = service.verifyForPayment(scope, null, null, "web", "ALIPAY",
            new BigDecimal("100.00"), "CNY", "Bearer token");
        assertThat(result.releaseNo()).isEqualTo("REL-PAY-1");
        assertThat(result.source()).isEqualTo("CACHE_OFFLINE");
        assertThat(result.contentHash()).hasSize(64);
    }

    @Test
    void deniesDisallowedChannelMethodAndAmount() throws Exception {
        PaymentPolicySnapshot snapshot = cached("""
            {"payment":{"allowedMethods":["ALIPAY"],"maxAmount":1000,"currency":"CNY",
             "channels":{"web":true,"retail":false}}}
            """);
        when(repository.findFirstByScopeKeyOrderByVerifiedAtDesc(any())).thenReturn(Optional.of(snapshot));

        assertThatThrownBy(() -> service.verifyForPayment(scope, null, null, "retail", "ALIPAY",
            new BigDecimal("100.00"), "CNY", "Bearer token"))
            .isInstanceOf(DcException.class).hasMessageContaining("channel retail is disabled");
        assertThatThrownBy(() -> service.verifyForPayment(scope, null, null, "web", "COD",
            new BigDecimal("100.00"), "CNY", "Bearer token"))
            .isInstanceOf(DcException.class).hasMessageContaining("not allowed");
        assertThatThrownBy(() -> service.verifyForPayment(scope, null, null, "web", "ALIPAY",
            new BigDecimal("5000.00"), "CNY", "Bearer token"))
            .isInstanceOf(DcException.class).hasMessageContaining("exceeds policy maximum");
        assertThatThrownBy(() -> service.verifyForPayment(scope, null, null, "web", "ALIPAY",
            new BigDecimal("100.00"), "USD", "Bearer token"))
            .isInstanceOf(DcException.class).hasMessageContaining("currency");
    }

    @Test
    void pinnedPolicyReleaseMustMatchVersionAndSignature() throws Exception {
        PaymentPolicySnapshot snapshot = cached("""
            {"payment":{"allowedMethods":["ALIPAY"],"maxAmount":1000,"currency":"CNY",
             "channels":{"web":true}}}
            """);
        when(repository.findByReleaseNo("REL-PAY-1")).thenReturn(Optional.of(snapshot));
        PaymentPolicyService.Snapshot pinned = service.verifyForPayment(scope, "REL-PAY-1", snapshot.getContentHash(),
            "web", "ALIPAY", new BigDecimal("100.00"), "CNY", "Bearer token");
        assertThat(pinned.source()).isEqualTo("CACHE_PINNED");
        assertThatThrownBy(() -> service.verifyForPayment(scope, "REL-PAY-1", "wrong-version",
            "web", "ALIPAY", new BigDecimal("100.00"), "CNY", "Bearer token"))
            .isInstanceOf(DcException.class).hasMessageContaining("Pinned policy version does not match");

        snapshot.setManifestSignature("0".repeat(64));
        assertThatThrownBy(() -> service.verifyForPayment(scope, "REL-PAY-1", snapshot.getContentHash(),
            "web", "ALIPAY", new BigDecimal("100.00"), "CNY", "Bearer token"))
            .isInstanceOf(DcException.class).hasMessageContaining("signature is invalid");
    }

    @Test
    void pinnedHistoricalPolicyRemainsVerifiableAfterReleaseTtlExpires() throws Exception {
        PaymentPolicySnapshot expired = cached("""
            {"payment":{"allowedMethods":["ALIPAY"],"maxAmount":1000,"currency":"CNY",
             "channels":{"web":true}}}
            """, LocalDateTime.now().minusHours(2));
        when(repository.findByReleaseNo("REL-PAY-1")).thenReturn(Optional.of(expired));

        PaymentPolicyService.Snapshot pinned = service.verifyForPayment(scope, "REL-PAY-1",
            expired.getContentHash(), "web", "ALIPAY", new BigDecimal("100.00"), "CNY", "Bearer token");
        assertThat(pinned.source()).isEqualTo("CACHE_PINNED");
        assertThat(pinned.releaseNo()).isEqualTo("REL-PAY-1");
    }
}
