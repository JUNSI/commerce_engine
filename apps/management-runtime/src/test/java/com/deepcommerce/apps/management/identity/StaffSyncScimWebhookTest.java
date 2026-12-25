package com.deepcommerce.apps.management.identity;

import com.deepcommerce.apps.management.ManagementRuntimeApplication;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(classes = ManagementRuntimeApplication.class)
@ActiveProfiles("management-api")
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:staff_scim_webhook_test;DB_CLOSE_DELAY=-1;MODE=MySQL",
    "ce.identity.myaccess.enabled=true",
    "ce.identity.myaccess.webhook.secret=test-webhook-secret-32-bytes!!",
    "ce.outbox.relay.enabled=false"
})
class StaffSyncScimWebhookTest {

    @Autowired StaffSyncService service;
    @Autowired StaffIdentityRepository staffIdentityRepository;
    @Autowired StaffRoleMappingRepository staffRoleMappingRepository;
    @Autowired ObjectMapper objectMapper;

    @BeforeEach
    void clean() {
        staffRoleMappingRepository.deleteAll();
        staffIdentityRepository.deleteAll();
    }

    @Test
    @SuppressWarnings("unchecked")
    void scimCreateListPatchAndDeleteLifecycleWorks() {
        Map<String, Object> created = service.scimCreate(Map.of(
            "id", "MA-100", "userName", "claire", "active", true,
            "roles", List.of(Map.of("value", "ops"), Map.of("value", "cs"))));
        assertEquals("MA-100", created.get("id"));
        assertEquals(true, created.get("active"));
        Map<String, Object> list = service.scimList("userName eq \"claire\"");
        assertEquals(1, list.get("totalResults"));

        Map<String, Object> offboarded = service.scimPatch("MA-100",
            Map.of("Operations", List.of(Map.of("op", "replace", "path", "active", "value", false))));
        assertEquals(false, offboarded.get("active"));
        assertEquals(false, staffIdentityRepository.findByExternalId("MA-100").orElseThrow().getActive());

        service.scimDelete("MA-100");
        assertEquals(false, staffIdentityRepository.findByExternalId("MA-100").orElseThrow().getActive());
        assertTrue(staffRoleMappingRepository.findByExternalId("MA-100").isEmpty());
    }

    @Test
    void webhookRejectsBadSignatureAndAppliesSignedPayload() throws Exception {
        long ts = Instant.now().getEpochSecond();
        String raw = "{\"event\":\"staff.updated\",\"staff\":{\"externalId\":\"MA-200\",\"username\":\"david\",\"active\":true,\"roles\":[\"ops\"]}}";
        DcException bad = assertThrows(DcException.class,
            () -> service.handleWebhook(raw, "deadbeef", String.valueOf(ts)));
        assertTrue(bad.getErrorCode() == DcErrorCode.FORBIDDEN || bad.getErrorCode() == DcErrorCode.UNAUTHORIZED);

        String sig = hmac("test-webhook-secret-32-bytes!!", ts + "\n" + raw);
        Map<String, Object> result = service.handleWebhook(raw, "sha256=" + sig, String.valueOf(ts));
        assertEquals("CREATED", result.get("outcome"));
        assertEquals("david", staffIdentityRepository.findByExternalId("MA-200").orElseThrow().getUsername());

        String staleTs = String.valueOf(Instant.now().minusSeconds(600).getEpochSecond());
        String staleSig = hmac("test-webhook-secret-32-bytes!!", staleTs + "\n" + raw);
        DcException stale = assertThrows(DcException.class,
            () -> service.handleWebhook(raw, staleSig, staleTs));
        assertEquals(DcErrorCode.UNAUTHORIZED, stale.getErrorCode());
    }

    @Test
    void webhookSecretMissingFailsClosed() {
        ReflectionTestUtils.setField(service, "webhookSecret", "");
        try {
            DcException error = assertThrows(DcException.class,
                () -> service.handleWebhook("{}", "sig", "1"));
            assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        } finally {
            ReflectionTestUtils.setField(service, "webhookSecret", "test-webhook-secret-32-bytes!!");
        }
    }

    private static String hmac(String secret, String value) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
    }
}
