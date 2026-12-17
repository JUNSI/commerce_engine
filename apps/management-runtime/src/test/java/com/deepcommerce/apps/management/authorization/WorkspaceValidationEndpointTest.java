package com.deepcommerce.apps.management.authorization;

import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.apps.management.authorization.ManagementOperatorAssignmentsConfiguration.WorkspaceAssignments;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class WorkspaceValidationEndpointTest {
    private static final String PATH = "/admin/api/v1/auth/validate";
    private static final String PREFIX = "ce.management.operator-assignments.workspaces";
    private static final String GRANT = PREFIX + ".grants[0].";
    private static final Map<String, String> TARGET = Map.of("workspaceId", "w1", "tenant", "T1",
            "maison", "M1", "market", "CN", "seller", "S1");
    private final ApplicationContextRunner source = new ApplicationContextRunner()
            .withUserConfiguration(ManagementOperatorAssignmentsConfiguration.class);
    private final ApplicationContextRunner enabled = source.withPropertyValues(PREFIX + ".enabled=true",
            GRANT + "subject=alice", GRANT + "workspace-id=w1", GRANT + "tenant=T1",
            GRANT + "maison=M1", GRANT + "market=CN", GRANT + "seller=S1");

    @Test
    void onlyExplicitlyEnabledOnApiWithoutWorker() {
        for (String profiles : new String[]{"management-worker", "management-api,management-worker", "test", "management-api"}) {
            var runner = source.withUserConfiguration(WorkspaceValidationEndpoint.class)
                    .withBean(ObjectMapper.class, ObjectMapper::new)
                    .withPropertyValues("spring.profiles.active=" + profiles);
            runner.run(ctx -> assertThat(ctx).doesNotHaveBean(WorkspaceValidationEndpoint.class));
            runner.withPropertyValues(PREFIX + ".enabled=true").run(ctx ->
                    assertThat(ctx.getBeansOfType(WorkspaceValidationEndpoint.class)).hasSize(
                            profiles.equals("management-api") ? 1 : 0));
        }
    }

    @Test
    void verifiesEveryRequestAndRejectsAmbiguousOrDifferentTargets() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/verify", exchange -> {
            String token = exchange.getRequestHeaders().getFirst("Authorization");
            String scope = token.equals("Bearer incomplete") ? "{}"
                    : "{\"tenant\":\"T1\",\"maison\":\"M1\",\"market\":\"CN\",\"seller\":\"S1\"}";
            byte[] response = """
                    {"active":true,"sub":"%s","roles":[],"store_scope":[],"brand_scope":[],"channel_scope":[],
                     "active_transaction_scope":%s}
                    """.formatted(token.equals("Bearer bob") ? "bob" : "alice", scope).getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.sendResponseHeaders(token.equals("Bearer unavailable") ? 503 : 200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        try {
            enabled.withBean(ObjectMapper.class, ObjectMapper::new)
                    .withUserConfiguration(VerifiedAdminIdentityClient.class)
                    .withPropertyValues("spring.profiles.active=test",
                            "ce.identity.admin-verifier-url=http://127.0.0.1:" + server.getAddress().getPort() + "/verify")
                    .run(ctx -> {
                        var client = ctx.getBean(VerifiedAdminIdentityClient.class);
                        var mvc = MockMvcBuilders.standaloneSetup(new WorkspaceValidationEndpoint(
                                client, ctx.getBean(WorkspaceAssignments.class))).build();
                        mvc.perform(target("alice").header("X-Workspace-Id", "w1")).andExpect(status().isOk())
                                .andExpect(header().string("Cache-Control", "no-store")).andExpect(content().json("""
                                {"valid":true,"userId":"alice","workspaceId":"w1","tenant":"T1",
                                 "maison":"M1","market":"CN","seller":"S1"}
                                """, true));
                        mvc.perform(target("bob").header("X-User-Id", "alice").header("X-Roles", "ADMIN"))
                                .andExpect(status().isForbidden());
                        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
                        mvc.perform(target("alice")).andExpect(status().isOk());
                        mvc.perform(target("incomplete")).andExpect(status().isForbidden());
                        mvc.perform(target("unavailable")).andExpect(status().isServiceUnavailable());
                        mvc.perform(target("alice").header("Authorization", "Bearer bob")).andExpect(status().isUnauthorized());
                        mvc.perform(target("alice").header("X-Workspace-Id", "w2")).andExpect(status().isForbidden());
                        mvc.perform(target("alice").header("X-Workspace-Id", "w1", "w1")).andExpect(status().isForbidden());
                        mvc.perform(target("alice").param("role", "ADMIN")).andExpect(status().isForbidden());
                        for (String key : TARGET.keySet()) {
                            var missing = get(PATH).header("Authorization", "Bearer alice");
                            TARGET.forEach((k, v) -> { if (!key.equals(k)) missing.param(k, v); });
                            mvc.perform(missing).andExpect(status().isForbidden());
                            mvc.perform(missing.param(key, "other")).andExpect(status().isForbidden());
                            mvc.perform(target("alice").param(key, "other")).andExpect(status().isForbidden());
                        }
                        enabled.withPropertyValues(PREFIX + ".grants[1].workspace-id=*").run(broken ->
                                MockMvcBuilders.standaloneSetup(new WorkspaceValidationEndpoint(client,
                                        broken.getBean(WorkspaceAssignments.class))).build()
                                        .perform(target("alice")).andExpect(status().isServiceUnavailable()));
                    });
        } finally {
            server.stop(0);
        }
    }

    private static MockHttpServletRequestBuilder target(String token) {
        var request = get(PATH).header("Authorization", "Bearer " + token);
        TARGET.forEach(request::param);
        return request;
    }
}
