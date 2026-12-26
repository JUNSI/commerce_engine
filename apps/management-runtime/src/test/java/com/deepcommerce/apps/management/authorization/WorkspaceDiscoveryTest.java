package com.deepcommerce.apps.management.authorization;

import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.apps.management.authorization.ManagementOperatorAssignmentsConfiguration.WorkspaceAssignments;
import com.deepcommerce.apps.management.authorization.ManagementOperatorAssignmentsConfiguration.WorkspaceGrant;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class WorkspaceDiscoveryTest {
    private static final String PATH = "/admin/api/v1/auth/workspaces";
    private static final String VALIDATE = "/admin/api/v1/auth/validate";
    private final AtomicBoolean revoked = new AtomicBoolean();
    private final WorkspaceAssignments grants = new WorkspaceAssignments(Optional.of(Set.of(
            grant("alice", "w2", "Tenant", "A"), grant("alice", "w1", "Tenant", "A"),
            grant("alice", "another", "Tenant", "B"), grant("bob", "private", "Tenant", "A"),
            grant("alice", "case", "tenant", "A"), grant("alice", "accent", "Ténant", "A"),
            new WorkspaceGrant("alice", "other-market", "Tenant", "A", "HK", "Seller"),
            new WorkspaceGrant("alice", "other-seller", "Tenant", "A", "CN", "seller"))));
    private HttpServer verifier;
    private ApplicationContextRunner runner;

    private static WorkspaceGrant grant(String user, String id, String tenant, String maison) {
        return new WorkspaceGrant(user, id, tenant, maison, "CN", "Seller");
    }

    @BeforeEach void start() throws Exception {
        verifier = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        verifier.createContext("/verify", exchange -> {
            String token = exchange.getRequestHeaders().getFirst("Authorization");
            int status = revoked.get() ? 401 : "Bearer down".equals(token) ? 503 : 200;
            String subject = "Bearer bob".equals(token) ? "bob" : "alice";
            String maison = "Bearer B".equals(token) ? "B" : "Bearer unknown".equals(token) ? "Z" : "A";
            String scope = "Bearer incomplete".equals(token) ? "{}" : """
                    {"tenant":"Tenant","maison":"%s","market":"CN","seller":"Seller"}
                    """.formatted(maison);
            String result = status == 401 ? "{\"active\":false,\"error\":\"REVOKED\"}" : """
                    {"active":true,"sub":"%s","roles":[],"store_scope":[],"channel_scope":[],"brand_scope":[],
                     "active_transaction_scope":%s}
                    """.formatted(subject, scope);
            byte[] bytes = result.getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        verifier.start();
        runner = new ApplicationContextRunner().withBean(ObjectMapper.class, ObjectMapper::new)
                .withUserConfiguration(VerifiedAdminIdentityClient.class)
                .withPropertyValues("spring.profiles.active=test",
                        "ce.identity.admin-verifier-url=http://127.0.0.1:" + verifier.getAddress().getPort() + "/verify");
    }

    @AfterEach void stop() { verifier.stop(0); }

    private MockMvc routes(VerifiedAdminIdentityClient client, WorkspaceAssignments assignments) {
        return MockMvcBuilders.standaloneSetup(new WorkspaceValidationEndpoint(client, assignments)).build();
    }

    @Test void cleanSessionDiscoversOnlyCurrentGrantsAndSelectionRequiresFreshOnlineValidation() {
        runner.run(ctx -> {
            var mvc = routes(ctx.getBean(VerifiedAdminIdentityClient.class), grants);
            var result = mvc.perform(get(PATH).header("Authorization", "Bearer A")
                            .header("X-User-Id", "bob").header("X-CE-Maison-Id", "B"))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(content().json("""
                            {"userId":"alice","workspaces":[
                             {"workspaceId":"w1","tenant":"Tenant","maison":"A","market":"CN","seller":"Seller"},
                             {"workspaceId":"w2","tenant":"Tenant","maison":"A","market":"CN","seller":"Seller"}]}
                            """, true)).andReturn();
            var selected = new ObjectMapper().readTree(result.getResponse().getContentAsString()).get("workspaces").get(0);
            var request = get(VALIDATE).header("Authorization", "Bearer A");
            selected.fields().forEachRemaining(entry -> request.param(entry.getKey(), entry.getValue().asText()));
            mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(true));
            revoked.set(true);
            mvc.perform(request).andExpect(status().isUnauthorized());
            mvc.perform(get(PATH).header("Authorization", "Bearer A")).andExpect(status().isUnauthorized())
                    .andExpect(header().string("Cache-Control", "no-store"));
        });
    }

    @Test void switchingSubjectScopeOrLosingIdentityCannotReuseAnotherResponse() {
        runner.run(ctx -> {
            var mvc = routes(ctx.getBean(VerifiedAdminIdentityClient.class), grants);
            mvc.perform(get(PATH).header("Authorization", "Bearer B")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.workspaces.length()").value(1))
                    .andExpect(jsonPath("$.workspaces[0].workspaceId").value("another"));
            mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
            mvc.perform(get(PATH).header("Authorization", "Bearer bob")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.userId").value("bob")).andExpect(jsonPath("$.workspaces.length()").value(1))
                    .andExpect(jsonPath("$.workspaces[0].workspaceId").value("private"));
            mvc.perform(get(PATH).header("Authorization", "Bearer A")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.workspaces.length()").value(2));
        });
    }

    @Test void callerCannotChooseScopeAndMalformedOrUnavailableSourcesFailClosed() {
        runner.run(ctx -> {
            var client = ctx.getBean(VerifiedAdminIdentityClient.class);
            var mvc = routes(client, grants);
            mvc.perform(get(PATH).header("Authorization", "Bearer A", "Bearer B")).andExpect(status().isUnauthorized());
            mvc.perform(get(PATH).header("Authorization", "Bearer A").param("tenant", "Tenant"))
                    .andExpect(status().isForbidden());
            mvc.perform(get(PATH).header("Authorization", "Bearer A").header("X-Workspace-Id", "w1"))
                    .andExpect(status().isForbidden());
            for (var name : new String[]{"unknown", "incomplete"}) {
                mvc.perform(get(PATH).header("Authorization", "Bearer " + name)).andExpect(status().isForbidden());
            }
            mvc.perform(get(PATH).header("Authorization", "Bearer down")).andExpect(status().isServiceUnavailable());
            routes(client, new WorkspaceAssignments(Optional.empty())).perform(get(PATH).header("Authorization", "Bearer A"))
                    .andExpect(status().isServiceUnavailable());
        });
    }
}
