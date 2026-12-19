package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.domain.adapter.Adapter;
import com.deepcommerce.adminbff.domain.adapter.AdapterRepository;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P0 U0-08/U0-10/U0-12: legacy adapter governance writes are retired and
 * Payment Runtime connectors are read-only, leaving Integration Runtime as the
 * single authority for connector configuration/binding/availability.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ce.admin.auth.mode=jwt",
        "ce.admin.auth.hmac-secret=0123456789abcdef0123456789abcdef",
        "ce.admin.auth.issuer=ce-local-dev",
        "ce.admin.auth.audience=admin-bff",
        "ce.admin.auth.require-mfa=true",
        "ce.admin.auth.trusted-headers=false"
})
class LegacyAdapterRetirementTest {

    static {
        if (System.getProperty("ce.auth.config.key") == null) {
            System.setProperty("ce.auth.config.key", "admin-bff-test-config-key");
        }
    }

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    @Autowired private MockMvc mockMvc;
    @Autowired private AdapterRepository adapterRepository;

    private String adminToken() throws Exception {
        List<String> roles = List.of("sys_admin");
        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
                .subject("legacy-admin")
                .issuer("ce-local-dev")
                .audience("admin-bff")
                .claim("preferred_username", "legacy-admin")
                .claim("roles", roles)
                .claim("realm_access", Map.of("roles", roles))
                .claim("tenant", "maison-a")
                .claim("maison", "maison-a")
                .claim("workspaceId", "maison-cartier")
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
    void legacyAdapterGovernanceWritesAreRetiredWithExplicitGone() throws Exception {
        String token = adminToken();
        mockMvc.perform(post("/admin/api/v1/adapters")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vendor\":\"legacy-oms\",\"type\":\"OMS\"}"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.message", containsString("LEGACY_ENDPOINT_RETIRED")));

        mockMvc.perform(post("/admin/api/v1/adapters/switch")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toVendor\":\"oms-baozun\",\"reason\":\"legacy\"}"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.message", containsString("Integration Runtime")));

        mockMvc.perform(post("/admin/api/v1/adapters/oms-baison/test-interface")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"httpMethod\":\"POST\",\"path\":\"/x\"}"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.message", containsString("LEGACY_ENDPOINT_RETIRED")));

        // Read views remain available for governance compatibility.
        mockMvc.perform(get("/admin/api/v1/adapters").header("Authorization", token))
                .andExpect(status().isOk());
    }

    @Test
    void paymentRuntimeConnectorIsReadOnlyForRuntimeHooks() throws Exception {
        if (adapterRepository.findByVendor("pay-alipay-legacy").isEmpty()) {
            Adapter adapter = new Adapter();
            adapter.setVendor("pay-alipay-legacy");
            adapter.setDisplayName("Alipay legacy");
            adapter.setType("PAY");
            adapter.setActive(true);
            adapterRepository.save(adapter);
        }
        mockMvc.perform(post("/admin/api/v1/adapters/pay-alipay-legacy/handoff")
                        .header("Authorization", adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderNo\":\"ORD-1\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("READ_ONLY")));
    }
}
