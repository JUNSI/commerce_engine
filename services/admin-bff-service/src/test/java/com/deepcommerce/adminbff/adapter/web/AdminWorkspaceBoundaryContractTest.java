package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.domain.audit.AuditLogRepository;
import com.deepcommerce.adminbff.infrastructure.client.PaymentServiceClient;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ce.admin.auth.mode=jwt",
        "ce.admin.auth.hmac-secret=0123456789abcdef0123456789abcdef",
        "ce.admin.auth.issuer=ce-local-dev",
        "ce.admin.auth.audience=admin-bff",
        "ce.admin.auth.require-mfa=true",
        "ce.admin.auth.trusted-headers=false",
        "ce.admin.auth.dev-password=super-secret-password"
})
class AdminWorkspaceBoundaryContractTest {

    static {
        if (System.getProperty("ce.auth.config.key") == null) {
            System.setProperty("ce.auth.config.key", "admin-bff-test-config-key");
        }
    }

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    @Autowired private MockMvc mockMvc;
    @Autowired private AuditLogRepository auditLogRepository;
    @MockBean private PaymentServiceClient paymentServiceClient;

    private String token(String subject, List<String> roles, String tenant, String maison, String workspaceId) throws Exception {
        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
                .subject(subject)
                .issuer("ce-local-dev")
                .audience("admin-bff")
                .claim("preferred_username", subject)
                .claim("roles", roles)
                .claim("realm_access", Map.of("roles", roles))
                .claim("tenant", tenant)
                .claim("maison", maison == null ? "" : maison)
                .claim("workspaceId", workspaceId)
                .claim("acr", "mfa")
                .claim("kind", "SERVICE")
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(Instant.now()))
                .expirationTime(Date.from(Instant.now().plusSeconds(300)));
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), builder.build());
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return "Bearer " + jwt.serialize();
    }

    @Test
    void groupWorkspaceGets403WithClearCodeOnCommercialDataAndWrites() throws Exception {
        String groupToken = token("group-admin", List.of("ops_lead", "sys_admin"), "group", "", "group-richemont");

        mockMvc.perform(get("/admin/api/v1/payments").header("Authorization", groupToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message", containsString("WORKSPACE_GROUP_COMMERCIAL_FORBIDDEN")));

        mockMvc.perform(get("/admin/api/v1/av/traces").header("Authorization", groupToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message", containsString("WORKSPACE_GROUP_COMMERCIAL_FORBIDDEN")));

        mockMvc.perform(get("/admin/api/v1/orders/risk-review").header("Authorization", groupToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message", containsString("WORKSPACE_GROUP_COMMERCIAL_FORBIDDEN")));

        mockMvc.perform(post("/admin/api/v1/orders/1/cancel")
                        .header("Authorization", groupToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"test\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message", containsString("WORKSPACE_GROUP_COMMERCIAL_FORBIDDEN")));
    }

    @Test
    void groupWorkspaceIsDetectedFromWorkspaceClaimWithoutGroupTenant() throws Exception {
        String token = token("group-user", List.of("ops_lead"), "tenant-x", "", "group-richemont");
        mockMvc.perform(get("/admin/api/v1/payments").header("Authorization", token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message", containsString("WORKSPACE_GROUP_COMMERCIAL_FORBIDDEN")));
    }

    @Test
    void groupWorkspaceRetainsGovernanceEndpoints() throws Exception {
        String groupAdminToken = token("group-admin", List.of("sys_admin"), "group", "", "group-richemont");
        mockMvc.perform(get("/admin/api/v1/roles").header("Authorization", groupAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total", greaterThanOrEqualTo(14)))
                .andExpect(jsonPath("$.data.data[0].roleCode").exists());
    }

    @Test
    void serviceRegistryEndpointExposesRelativePathAndRealRegistry() throws Exception {
        String groupAdminToken = token("group-admin", List.of("sys_admin"), "group", "", "group-richemont");
        mockMvc.perform(get("/admin/api/v1/services/dependencies").header("Authorization", groupAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.path").value("contracts/dependencies.yaml"))
                .andExpect(jsonPath("$.data.yaml", containsString("dependencies:")));
    }

    @Test
    void maisonWorkspaceCanStillAccessCommercialData() throws Exception {
        when(paymentServiceClient.listPayments(anyInt(), anyInt(), any(), any()))
                .thenReturn(Map.of("data", Map.of("content", List.of(), "totalElements", 0, "last", true)));
        String maisonToken = token("maison-fin", List.of("fin"), "maison-a", "maison-a", "maison-cartier");
        mockMvc.perform(get("/admin/api/v1/payments").header("Authorization", maisonToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void missingAuthenticationIs401() throws Exception {
        mockMvc.perform(get("/admin/api/v1/orders"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void devLoginDoesNotPersistAuditSnapshotWithPasswordOrJwt() throws Exception {
        long before = auditLogRepository.count();
        mockMvc.perform(post("/admin/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ops\",\"password\":\"super-secret-password\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(true));
        assertEquals(before, auditLogRepository.count(), "login must not persist credentials/token snapshots");
    }
}
