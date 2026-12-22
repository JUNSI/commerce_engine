package com.deepcommerce.saga;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "ce.saga.governance.auth.enabled=true",
        "ce.saga.governance.internal-token=test-internal-token"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SagaGovernanceAuthTest {

    @Autowired MockMvc mockMvc;

    @Test
    void directRequestsWithoutVerifiedCredentialOrInternalTokenAreRejected() throws Exception {
        mockMvc.perform(get("/api/v1/sagas/definitions"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/sagas/definitions/gov-auth-test")
                        .header("X-User-Id", "spoofed-creator")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"yaml\":\"type: gov-auth-test\\nsteps: []\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void internalTokenStillRequiresPermissionAndUsesTrustedActorInsteadOfBodyOperator() throws Exception {
        String type = "gov-auth-" + UUID.randomUUID().toString().substring(0, 8);
        String yaml = "type: " + type + "\nname: Auth Test\nsteps:\n  - id: s1\n    name: Step\n    type: sync\n    service: order-service\n    action: CreateDraftOrder\n";

        mockMvc.perform(post("/api/v1/sagas/definitions/" + type)
                        .header("X-Internal-Service-Token", "test-internal-token")
                        .header("X-User-Id", "viewer-user")
                        .header("X-User-Roles", "viewer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"yaml\":\"" + yaml.replace("\"", "\\\"").replace("\n", "\\n") + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("sc:saga:edit")));

        mockMvc.perform(post("/api/v1/sagas/definitions/" + type)
                        .header("X-Internal-Service-Token", "test-internal-token")
                        .header("X-User-Id", "real-creator")
                        .header("X-Username", "real-creator")
                        .header("X-User-Roles", "integrator")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"yaml\":\"" + yaml.replace("\"", "\\\"").replace("\n", "\\n") + "\",\"operator\":\"body-spoof\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.createdBy").value("real-creator"));

        mockMvc.perform(get("/api/v1/sagas/definitions")
                        .header("X-Internal-Service-Token", "test-internal-token")
                        .header("X-User-Id", "auditor-user")
                        .header("X-User-Roles", "auditor"))
                .andExpect(status().isOk());
    }
}
