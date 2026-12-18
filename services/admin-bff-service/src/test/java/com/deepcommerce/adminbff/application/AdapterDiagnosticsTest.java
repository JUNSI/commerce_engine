package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.adapter.web.AdapterProxyController;
import com.deepcommerce.adminbff.adapter.web.CrmProxyController;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AdapterDiagnosticsTest {
    private static final String ROOT = "/admin/api/v1/";
    private static final String ADAPTER = ROOT + "adapters/oms/test-interface";
    private static final String CRM = ROOT + "crm/oms/test-interface";
    private static final String PLAN = "{\"planId\":\"contract-v1\"}";
    private final ObjectMapper mapper = new ObjectMapper();
    private final AtomicInteger calls = new AtomicInteger();
    private final MockEnvironment env = new MockEnvironment();
    private HttpServer integration;
    private volatile String body;
    private volatile String mode = "ok";

    @BeforeEach void start() throws Exception {
        integration = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        integration.createContext("/", exchange -> {
            try (exchange) {
                calls.incrementAndGet();
                body = exchange.getRequestURI() + " " + exchange.getRequestMethod() + " "
                        + exchange.getRequestHeaders().getFirst("Authorization");
                var request = mapper.readTree(exchange.getRequestBody());
                body += " " + request;
                var result = mapper.createObjectNode().put("attemptId", request.path("attemptId").asText())
                        .put("planId", "contract-v1").put("statusCode", 204).put("responseBody", "private-marker");
                if (mode.equals("wrong")) result.put("attemptId", "wrong");
                if (mode.equals("failed")) result.put("statusCode", 500);
                if (mode.equals("large")) result.put("responseBody", "x".repeat(5000));
                if (mode.equals("redirect")) exchange.getResponseHeaders().set("Location", "/not-allowed");
                var bytes = mapper.writeValueAsBytes(result);
                exchange.sendResponseHeaders(mode.equals("redirect") ? 302 : 200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        integration.start();
        env.setActiveProfiles("test");
        env.setProperty("ce.adapter-diagnostics.enabled", "true");
        env.setProperty("ce.adapter-diagnostics.endpoint", "http://127.0.0.1:" + integration.getAddress().getPort()
                + "/internal/v1/diagnostics/run");
        String prefix = "ce.adapter-diagnostics.grants[0].";
        env.setProperty(prefix + "subject", "operator");
        env.setProperty(prefix + "tenant", "T");
        env.setProperty(prefix + "maison", "A");
        env.setProperty(prefix + "market", "CN");
        env.setProperty(prefix + "seller", "Seller");
        env.setProperty(prefix + "channel", "WEB");
        env.setProperty(prefix + "family", "ADAPTER");
        env.setProperty(prefix + "vendor", "oms");
        env.setProperty(prefix + "plan-id", "contract-v1");
        login("A");
    }

    private void login(String maison) {
        UserContext.set(UserContext.builder().userId("operator").roles(Set.of("sys_admin")).channelScope(Set.of("WEB"))
                .activeTransactionScope(TransactionScope.builder().tenantId("T").maisonId(maison)
                        .marketId("CN").sellingEntityId("Seller").build()).build());
    }

    private MockMvc mvc() { return mvc(Optional.empty()); }

    private MockMvc mvc(Optional<ScopedCallMetrics> metrics) {
        var diagnostics = new AdapterDiagnostics(env, new StaticListableBeanFactory().getBeanProvider(SslBundles.class), mapper, metrics);
        var adapter = new AdapterProxyController(null, null, null, metrics, null, null, null,
                null, null, null, diagnostics, null, null, null);
        var crm = new CrmProxyController(null, null, null, null, null, null, null, null, mapper, diagnostics, null);
        return MockMvcBuilders.standaloneSetup(adapter, crm).build();
    }

    @AfterEach void close() {
        UserContext.clear();
        integration.stop(0);
    }

    @Test void onlyApprovedPlanCrossesBoundaryAndVendorPayloadNeverReturns() throws Exception {
        var mvc = mvc();
        mvc.perform(post(ADAPTER).contentType("application/json").header("Authorization", "Bearer private-marker").content(PLAN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.success").value(true))
                .andExpect(jsonPath("$.data.statusCode").value(204)).andExpect(jsonPath("$.data.responseBody").doesNotExist());
        assertTrue(body.startsWith("/internal/v1/diagnostics/run POST null "));
        assertTrue(body.contains("\"maison\":\"A\""));
        assertFalse(body.contains("private-marker"));
        mode = "failed";
        mvc.perform(post(ADAPTER).contentType("application/json").content(PLAN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.success").value(false));
        assertEquals(2, calls.get());
    }

    @Test void neitherRouteAcceptsDynamicTransportOrAnotherWorkspace() throws Exception {
        var mvc = mvc();
        for (String route : List.of(ADAPTER, CRM)) {
            for (String field : List.of("path", "headers", "httpMethod", "requestBody", "tenant")) {
                mvc.perform(post(route).contentType("application/json").content(PLAN.replace("}", ",\"" + field + "\":\"x\"}")))
                        .andExpect(status().isBadRequest());
            }
        }
        mvc.perform(post(CRM).contentType("application/json").content(PLAN)).andExpect(status().isForbidden());
        login("B");
        mvc.perform(post(ADAPTER).contentType("application/json").content(PLAN)).andExpect(status().isForbidden());
        login("A");
        UserContext.get().setChannelScope(Set.of("POS"));
        mvc.perform(post(ADAPTER).contentType("application/json").content(PLAN)).andExpect(status().isForbidden());
        UserContext.clear();
        mvc.perform(post(ADAPTER).contentType("application/json").content(PLAN)).andExpect(status().isUnauthorized());
        assertEquals(0, calls.get());
    }

    @Test void mismatchedLargeAndRedirectedResponsesCannotReportSuccess() throws Exception {
        var mvc = mvc();
        for (var failure : List.of("wrong", "large", "redirect")) {
            mode = failure;
            mvc.perform(post(ADAPTER).contentType("application/json").content(PLAN)).andExpect(status().isBadGateway());
        }
        assertEquals(3, calls.get());
    }

    @Test void onlyCorrelatedReceiptsReachTheAuthorizedDatabaseView() throws Exception {
        var db = ScopedCallMetricsTest.database();
        var mvc = mvc(Optional.of(new ScopedCallMetrics(db)));
        mvc.perform(post(ADAPTER).contentType("application/json").content(PLAN)).andExpect(status().isOk());
        mode = "wrong";
        mvc.perform(post(ADAPTER).contentType("application/json").content(PLAN)).andExpect(status().isBadGateway());
        mode = "failed";
        mvc.perform(post(ADAPTER).contentType("application/json").content(PLAN)).andExpect(status().isOk());
        mvc.perform(get(ROOT + "call-logs/oms")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.data[0].status").value("FAILED"))
                .andExpect(jsonPath("$.data.data[1].status").value("SUCCESS"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-marker"))));
        login("B");
        mvc.perform(get(ROOT + "call-logs/oms")).andExpect(jsonPath("$.data.total").value(0));
        assertEquals(2, db.getJdbcTemplate().queryForObject("SELECT COUNT(*) FROM management_call_metrics", Integer.class));
    }

    @Test void disabledAndMixedProfileCannotCallTestTransport() throws Exception {
        env.setProperty("ce.adapter-diagnostics.enabled", "false");
        mvc().perform(post(ADAPTER).contentType("application/json").content(PLAN)).andExpect(status().isServiceUnavailable());
        env.setProperty("ce.adapter-diagnostics.enabled", "true");
        env.setActiveProfiles("test", "production");
        assertThrows(IllegalArgumentException.class, this::mvc);
        assertEquals(0, calls.get());
    }
}
