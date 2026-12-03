package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommerceOrderExportMetadataClientTest {
    private static final String JOB_PATH = "/internal/commerce/order-export-jobs";
    private static final TransactionScope SCOPE = new TransactionScope(new TenantId("tenant&maison=injected"),
            new MaisonId("maison+encoded"), new MarketId("cn"), new SellingLegalEntityId("seller"));

    @Test
    void encodesScopeAndRefusesUnexpectedMetadata() throws Exception {
        var uri = new AtomicReference<String>();
        var auth = new AtomicReference<String>();
        var payload = new AtomicReference<>("{\"data\":[],\"page\":0,\"size\":2,\"total\":0}");
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(JOB_PATH, exchange -> {
            try (exchange) {
                uri.set(exchange.getRequestURI().getRawQuery());
                auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                exchange.getResponseHeaders().set("X-CE-Order-Export-Metadata", "v1");
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                byte[] bytes = payload.get().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var client = client(server, "test");
            assertThat(client.list(SCOPE, 0, 2).totalElements()).isZero();
            assertThat(uri.get()).isEqualTo("tenant=tenant%26maison%3Dinjected&maison=maison%2Bencoded&market=cn&seller=seller&page=0&size=2");
            assertThat(auth.get()).isEqualTo("Bearer service-fixture");
            payload.set("{\"data\":[],\"page\":0,\"size\":2,\"total\":1}");
            assertUnavailable(() -> client.list(SCOPE, 0, 2));
            payload.set("{\"id\":22,\"state\":\"COMPLETED\",\"rowCount\":5}");
            assertUnavailable(() -> client.detail(SCOPE, 21));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsRedirectsAndDoesNotTreatAnUnmarked404AsMissingBusinessData() throws Exception {
        var redirected = new AtomicInteger();
        var status = new AtomicInteger(307);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(JOB_PATH, exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Location", "/other");
                exchange.sendResponseHeaders(status.get(), -1);
            }
        });
        server.createContext("/other", exchange -> {
            try (exchange) {
                redirected.incrementAndGet();
                exchange.sendResponseHeaders(500, -1);
            }
        });
        server.start();
        try {
            assertUnavailable(() -> client(server, "test").detail(SCOPE, 22));
            assertThat(redirected.get()).isZero();
            status.set(404);
            assertUnavailable(() -> client(server, "test").detail(SCOPE, 22));
            assertUnavailable(() -> client(server, "production").detail(SCOPE, 22));
        } finally {
            server.stop(0);
        }
    }

    private static CommerceOrderExportMetadataClient client(HttpServer server, String profile) {
        var environment = new MockEnvironment();
        environment.setActiveProfiles(profile);
        var beans = new DefaultListableBeanFactory();
        beans.registerSingleton("credentials", (CommerceExportServiceCredentials) scope -> Optional.of("Bearer service-fixture"));
        return new CommerceOrderExportMetadataClient("http://127.0.0.1:" + server.getAddress().getPort(), environment,
                beans.getBeanProvider(CommerceExportServiceCredentials.class));
    }

    private static void assertUnavailable(Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(DcException.class, error -> {
            assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
            assertThat(error.isRetryable()).isTrue();
        });
    }
}
