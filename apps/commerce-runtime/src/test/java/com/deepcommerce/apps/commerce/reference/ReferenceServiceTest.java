package com.deepcommerce.apps.commerce.reference;

import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReferenceServiceTest {

    private static final String SALES_CONTEXT = """
        {"maisons":[{"tenantId":"maison-a","maisonId":"maison-a",
          "stores":[{"id":"S1","code":"SH001","channel":"retail"}],
          "identities":[{"customerId":"C1","displayName":"Client A"}],
          "products":[{"sku":"RING-001","unitPrice":1000,"currency":"CNY"}],
          "sellingEntities":[{"id":"SE1","currency":"CNY"}],
          "merchants":[{"id":"M1","paymentMethod":"ALIPAY"}]}],
         "products":[{"sku":"RING-001","unitPrice":1000,"currency":"CNY"}],
         "source":"INTEGRATION_PROJECTION"}
        """;

    private static final String EMPTY_CONTEXT = """
        {"maisons":[],"products":[],"sync":{"status":"NOT_SYNCED","itemCount":0}}
        """;

    private static final String OPTIONS_RESPONSE = """
        {"items":[{"sourceSystem":"CRM","sourceId":"C1","syncStatus":"SYNCED",
          "payload":{"customerId":"C1","displayName":"Client A","type":"registered"}}],
         "total":41,"page":0,"size":20,"hasNext":true,
         "source":"INTEGRATION_PROJECTION",
         "sync":{"status":"SYNCED","itemCount":1}}
        """;

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private HttpServer server(int status, String body) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> respond(exchange, status, body));
        server.start();
        return server;
    }

    private String url(HttpServer server, String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    @Test
    void usesIntegrationProjectionReadOnlyWhenAvailable() throws Exception {
        HttpServer integration = server(200, "{\"data\":" + SALES_CONTEXT + "}");
        try {
            ReferenceService service = new ReferenceService(
                new ObjectMapper(), url(integration, ""), "", false);
            var result = service.salesContext("Bearer token",
                TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
            assertThat(result.get("source")).isEqualTo("INTEGRATION_PROJECTION");
            assertThat((List<?>) result.get("maisons")).hasSize(1);
        } finally {
            integration.stop(0);
        }
    }

    @Test
    void usesSyntheticOnlyWhenExplicitlyEnabledAndProjectionEmpty() throws Exception {
        HttpServer integration = server(200, "{\"data\":" + EMPTY_CONTEXT + "}");
        HttpServer management = server(200, "{\"data\":" + SALES_CONTEXT + "}");
        try {
            ReferenceService service = new ReferenceService(new ObjectMapper(),
                url(integration, ""), url(management, ""), true);
            var result = service.salesContext("Bearer token",
                TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
            assertThat((List<?>) result.get("maisons")).hasSize(1);
        } finally {
            integration.stop(0);
            management.stop(0);
        }
    }

    @Test
    void failsClosedInProductionWhenProjectionEmptyAndSyntheticDisabled() throws Exception {
        HttpServer integration = server(200, "{\"data\":" + EMPTY_CONTEXT + "}");
        try {
            ReferenceService service = new ReferenceService(new ObjectMapper(), url(integration, ""), "", false);
            assertThatThrownBy(() -> service.salesContext("Bearer token",
                TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build()))
                .isInstanceOf(DcException.class);
        } finally {
            integration.stop(0);
        }
    }

    @Test
    void optionsUsesBoundedServerSearchAndExtractsPayloads() throws Exception {
        AtomicReference<String> requestedUri = new AtomicReference<>();
        HttpServer integration = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        integration.createContext("/", exchange -> {
            requestedUri.set(exchange.getRequestURI().toString());
            respond(exchange, 200, "{\"data\":" + OPTIONS_RESPONSE + "}");
        });
        integration.start();
        try {
            ReferenceService service = new ReferenceService(new ObjectMapper(), url(integration, ""), "", false);
            Map<String, Object> result = service.options("customers", "Client A", null, 0, 20,
                "Bearer token", TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
            assertThat(result.get("total")).isEqualTo(41L);
            assertThat(result.get("hasNext")).isEqualTo(true);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
            assertThat(items).hasSize(1);
            assertThat(items.get(0).get("customerId")).isEqualTo("C1");
            assertThat(items.get(0).get("displayName")).isEqualTo("Client A");
            assertThat(items.get(0).get("_sourceSystem")).isEqualTo("CRM");
            assertThat(requestedUri.get()).contains("/api/v1/integrations/master-data/customers")
                .contains("page=0").contains("size=20").contains("q=Client+A");
        } finally {
            integration.stop(0);
        }
    }

    @Test
    void optionsFallsBackToExplicitSyntheticSeedOnlyWhenEnabled() throws Exception {
        HttpServer integration = server(503, "{}");
        HttpServer management = server(200, "{\"data\":" + SALES_CONTEXT + "}");
        try {
            ReferenceService service = new ReferenceService(new ObjectMapper(),
                url(integration, ""), url(management, ""), true);
            Map<String, Object> result = service.options("stores", null, "retail", 0, 20,
                "Bearer token", TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
            assertThat(result.get("source")).isEqualTo("SYNTHETIC_SEED");
            assertThat(result.get("total")).isEqualTo(1);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
            assertThat(items.get(0).get("id")).isEqualTo("S1");

            ReferenceService production = new ReferenceService(new ObjectMapper(),
                url(integration, ""), url(management, ""), false);
            assertThatThrownBy(() -> production.options("stores", null, "retail", 0, 20,
                "Bearer token", TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build()))
                .isInstanceOf(DcException.class);
        } finally {
            integration.stop(0);
            management.stop(0);
        }
    }

    @Test
    void optionsRejectsUnsupportedDomainAndGroupScope() throws Exception {
        HttpServer integration = server(200, "{\"data\":" + OPTIONS_RESPONSE + "}");
        try {
            ReferenceService service = new ReferenceService(new ObjectMapper(), url(integration, ""), "", false);
            assertThatThrownBy(() -> service.options("orders", null, null, 0, 20,
                "Bearer token", TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build()))
                .isInstanceOf(DcException.class);
            assertThatThrownBy(() -> service.options("customers", null, null, 0, 20,
                "Bearer token", TransactionScope.builder().tenantId("group").maisonId("group").build()))
                .isInstanceOf(DcException.class);
        } finally {
            integration.stop(0);
        }
    }
}
