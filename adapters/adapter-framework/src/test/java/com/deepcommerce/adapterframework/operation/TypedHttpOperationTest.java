package com.deepcommerce.adapterframework.operation;

import com.deepcommerce.adapterframework.http.BaseHttpAdapter;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import static org.junit.jupiter.api.Assertions.*;

/** Real loopback HTTP fixtures only; no actual OMS or business outcome acceptance. */
class TypedHttpOperationTest {
    static final class FixtureClient extends BaseHttpAdapter implements AutoCloseable {
        FixtureClient(int port) {
            super(WebClient.builder().baseUrl("http://127.0.0.1:" + port).build(), CircuitBreakerRegistry.ofDefaults(),
                    RetryRegistry.ofDefaults(), TimeLimiterRegistry.ofDefaults(),
                    ScopedOperationExecutorTest.fixtureExecutor(Duration.ofSeconds(3), 2, 3));
        }
        @Override protected String adapterName() { return "oms-a"; }
        ExternalOperationResult send(String path, Function<String, ExternalObservation> decode) {
            var request = ScopedOperationExecutorTest.mutation("tenant-a", "oms-a");
            return send(request, path, decode);
        }
        ExternalOperationResult send(OmsOperationRequest request, String path, Function<String, ExternalObservation> decode) {
            return postOperation(request, OperationSource.FIXTURE, path, request.command(), decode);
        }
        ExternalOperationResult query(String path) {
            return queryOperation(ScopedOperationExecutorTest.query("tenant-a", "oms-a", "synthetic-external-1"),
                    OperationSource.FIXTURE, path, body -> new ExternalObservation(OperationStatus.SUCCEEDED, body, "QUERY_ORIGINAL"));
        }
        @Override public void close() { closeOperationExecutor(); }
    }

    @Test
    void configuredRegistryRoutesTypedHttpWithExactTenantAndRequestAndNeverUsesLegacyDispatch() throws Exception {
        var calls = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/typed", exchange -> {
            calls.incrementAndGet();
            byte[] body = (exchange.getRequestHeaders().getFirst("X-Tenant-Id") + "-external").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        server.start();
        try (var client = new FixtureClient(server.getAddress().getPort())) {
            var registry = new AdapterRegistry(ScopedOperationExecutorTest.fixtureEnvironment());
            var configured = new ConnectorSourceGuardTest.ReferenceOnlyAdapter(OperationSource.FIXTURE) {
                @Override public String vendor() { return "oms-a"; }
                @Override public ExternalOperationResult operate(OmsOperationRequest request) {
                    return client.send(request, "/typed", body -> new ExternalObservation(OperationStatus.SUCCEEDED, body, "SYNTHETIC_ACCEPTANCE"));
                }
            };
            registry.registerOms(configured);
            for (String tenant : new String[]{"tenant-a", "tenant-b"}) {
                var request = ScopedOperationExecutorTest.mutation(tenant, "oms-a");
                registry.registerTypedOms(new OmsConnectorBinding(request.scope(), configured));
                var result = registry.operateOms("oms-a", request);
                assertEquals(OperationStatus.SUCCEEDED, result.status());
                assertEquals(request, result.request());
                assertEquals(tenant + "-external", result.externalOperationId());
                assertEquals(OperationSource.FIXTURE, result.source());
            }
            assertEquals(OperationStatus.MISCONFIGURED, registry.operateOms("other-oms", ScopedOperationExecutorTest.mutation("tenant-a", "oms-a")).status());
            var unconfigured = ScopedOperationExecutorTest.mutation("not-configured", "oms-a");
            assertEquals(OperationStatus.MISCONFIGURED, registry.operateOms("oms-a", unconfigured).status());
            assertThrows(IllegalStateException.class, () -> registry.registerTypedOms(
                    new OmsConnectorBinding(new OperationScope("tenant-a", "oms-a"), configured)));
            assertEquals(2, calls.get());
            assertEquals(0, configured.legacyCalls.get());
        } finally { server.stop(0); }
    }

    @Test
    void actualHttpCredentialsFailureIsMisconfiguredAndNeverRetried() throws Exception {
        var calls = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/auth", exchange -> {
            calls.incrementAndGet();
            exchange.sendResponseHeaders(401, -1); exchange.close();
        });
        server.start();
        try (var client = new FixtureClient(server.getAddress().getPort())) {
            var result = client.send("/auth", body -> { fail("401 must not be decoded as success"); return null; });
            assertEquals(OperationStatus.MISCONFIGURED, result.status());
            assertEquals(OperationSource.FIXTURE, result.source());
            assertEquals(1, calls.get());
            assertEquals(OperationStatus.MISCONFIGURED, client.query("/auth").status());
            assertEquals(2, calls.get());
        } finally { server.stop(0); }
    }

    @Test
    void actualHttpExplicitRejectionDiffersFromSuccessAndPreservesRequestContext() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/reject", exchange -> {
            assertEquals("tenant-a", exchange.getRequestHeaders().getFirst("X-Tenant-Id"));
            assertEquals("request-original", exchange.getRequestHeaders().getFirst("X-Request-Id"));
            byte[] body = "REJECTED".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body); exchange.close();
        });
        server.start();
        try (var client = new FixtureClient(server.getAddress().getPort())) {
            var result = client.send("/reject", body -> {
                assertEquals("REJECTED", body);
                return new ExternalObservation(OperationStatus.REJECTED, null, "SYNTHETIC_BUSINESS_REJECTION");
            });
            assertEquals(OperationStatus.REJECTED, result.status());
            assertEquals("request-original", result.request().requestReference());
        } finally { server.stop(0); }
    }

    @Test
    void actualHttpTransientQueryIsBoundedButMutationIsNotRepeated() throws Exception {
        var calls = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/unavailable", exchange -> {
            calls.incrementAndGet(); exchange.sendResponseHeaders(503, -1); exchange.close();
        });
        server.start();
        try (var client = new FixtureClient(server.getAddress().getPort())) {
            assertEquals(OperationStatus.UNKNOWN, client.send("/unavailable", body -> { fail(); return null; }).status());
            assertEquals(1, calls.get());
            assertEquals(OperationStatus.UNAVAILABLE, client.query("/unavailable").status());
            assertEquals(4, calls.get());
        } finally { server.stop(0); }
    }

    @Test
    void actualHttp2xxWithEmptyOrUnrecognizedBodyCannotProduceFakeSuccess() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/empty", exchange -> { exchange.sendResponseHeaders(204, -1); exchange.close(); });
        server.createContext("/malformed", exchange -> {
            byte[] body = "not-a-provider-result".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        server.start();
        try (var client = new FixtureClient(server.getAddress().getPort())) {
            assertEquals(OperationStatus.UNKNOWN, client.send("/empty", body -> { fail(); return null; }).status());
            assertEquals(OperationStatus.UNKNOWN, client.send("/malformed", body -> {
                throw new IllegalArgumentException("Unrecognized provider response");
            }).status());
        } finally { server.stop(0); }
    }
}
