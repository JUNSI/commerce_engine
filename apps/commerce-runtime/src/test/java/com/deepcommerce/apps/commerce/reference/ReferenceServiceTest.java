package com.deepcommerce.apps.commerce.reference;

import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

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

    private HttpServer server(int status, String body) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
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
            assertThat((java.util.List<?>) result.get("maisons")).hasSize(1);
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
            assertThat((java.util.List<?>) result.get("maisons")).hasSize(1);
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
}
