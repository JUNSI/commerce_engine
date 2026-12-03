package com.deepcommerce.adapterframework.operation;

import com.deepcommerce.adapterframework.http.BaseHttpAdapter;
import com.deepcommerce.adapterframework.http.ResilienceBudget;
import com.deepcommerce.platform.trace.TraceContext;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriComponentsBuilder;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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
        ExternalObservation sendOnce(OmsOperationRequest request, String path) {
            return postObservation(request, path, request.command(),
                    body -> new ExternalObservation(OperationStatus.SUCCEEDED, body, "SYNTHETIC_ACCEPTANCE"));
        }
        ExternalOperationResult query(String path) {
            return queryOperation(ScopedOperationExecutorTest.query("tenant-a", "oms-a", "synthetic-external-1"),
                    OperationSource.FIXTURE, path, body -> new ExternalObservation(OperationStatus.SUCCEEDED, body, "QUERY_ORIGINAL"));
        }
        ExternalOperationResult queryOriginal(String path, OmsOperationRequest mutation) {
            var request = new OmsOperationRequest(mutation.scope(), "query-request",
                    new OmsCommand.QueryOriginal(mutation.requestReference(), null));
            String uri = UriComponentsBuilder.fromPath(path)
                    .queryParam("originalRequestReference", mutation.requestReference()).encode().toUriString();
            return queryOperation(request, OperationSource.FIXTURE, uri,
                    body -> new ExternalObservation(OperationStatus.SUCCEEDED, body, "QUERY_ORIGINAL"));
        }
        @Override public void close() { closeOperationExecutor(); }
    }

    @Test
    void configuredRegistryRoutesTypedHttpWithExactTenantAndRequestAndNeverUsesLegacyDispatch() throws Exception {
        var calls = new AtomicInteger();
        var outboundTrace = new AtomicReference<String>();
        var outboundBudget = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/typed", exchange -> {
            calls.incrementAndGet();
            outboundTrace.set(exchange.getRequestHeaders().getFirst("traceparent"));
            outboundBudget.set(exchange.getRequestHeaders().getFirst("X-Budget-Remaining"));
            byte[] body = (exchange.getRequestHeaders().getFirst("X-Tenant-Id") + "-external").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        server.start();
        try (var client = new FixtureClient(server.getAddress().getPort());
             var registry = new AdapterRegistry(ScopedOperationExecutorTest.fixtureEnvironment())) {
            var legacy = new ConnectorSourceGuardTest.ReferenceOnlyAdapter(OperationSource.FIXTURE) {
                @Override public String vendor() { return "oms-a"; }
            };
            var configured = new OmsOperationConnector() {
                @Override public String vendor() { return "oms-a"; }
                @Override public OperationSource source() { return OperationSource.FIXTURE; }
                @Override public ExternalObservation observe(OmsOperationRequest request) {
                    return client.sendOnce(request, "/typed");
                }
            };
            registry.registerOms(legacy);
            for (String tenant : new String[]{"tenant-a", "tenant-b"}) {
                var request = ScopedOperationExecutorTest.mutation(tenant, "oms-a");
                registry.registerTypedOms(new OmsConnectorBinding(request.scope(), configured));
                String trace = "tenant-a".equals(tenant) ? "a".repeat(32) : "b".repeat(32);
                TraceContext.setTraceId(trace);
                ResilienceBudget.init("tenant-a".equals(tenant) ? 1 : 2);
                var result = registry.operateOms("oms-a", request);
                assertEquals(OperationStatus.SUCCEEDED, result.status());
                assertEquals(request, result.request());
                assertEquals(tenant + "-external", result.externalOperationId());
                assertEquals(OperationSource.FIXTURE, result.source());
                assertTrue(outboundTrace.get().startsWith("00-" + trace + "-"));
                assertEquals(Integer.toString(ResilienceBudget.getRemaining()), outboundBudget.get());
            }
            assertEquals(OperationStatus.MISCONFIGURED, registry.operateOms("other-oms", ScopedOperationExecutorTest.mutation("tenant-a", "oms-a")).status());
            var unconfigured = ScopedOperationExecutorTest.mutation("not-configured", "oms-a");
            assertEquals(OperationStatus.MISCONFIGURED, registry.operateOms("oms-a", unconfigured).status());
            assertThrows(IllegalStateException.class, () -> registry.registerTypedOms(
                    new OmsConnectorBinding(new OperationScope("tenant-a", "oms-a"), configured)));
            assertEquals(2, calls.get());
            assertEquals(0, legacy.legacyCalls.get());
        } finally {
            TraceContext.clear();
            ResilienceBudget.clear();
            server.stop(0);
        }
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
    void actualHttpConflictAndRateLimitCannotSettleTheOriginalOperation() throws Exception {
        var mutationCalls = new AtomicInteger();
        var queryCalls = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/conflict", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                mutationCalls.incrementAndGet();
                exchange.sendResponseHeaders(409, -1);
            }
        });
        server.createContext("/rate-limited", exchange -> {
            try (exchange) {
                queryCalls.incrementAndGet();
                exchange.getResponseHeaders().set("Retry-After", "30");
                exchange.sendResponseHeaders(429, -1);
            }
        });
        server.start();
        try (var client = new FixtureClient(server.getAddress().getPort())) {
            var conflict = client.send("/conflict", body -> {
                throw new AssertionError("An unmapped conflict is not a settled result");
            });
            assertEquals(OperationStatus.UNKNOWN, conflict.status());
            assertEquals(1, mutationCalls.get());
            assertEquals(OperationStatus.UNAVAILABLE, client.query("/rate-limited").status());
            assertEquals(1, queryCalls.get());
        } finally {
            server.stop(0);
        }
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

    @Test
    void actualLostMutationResponseCanBeQueriedWithoutRedispatch() throws Exception {
        var calls = new AtomicInteger();
        var acceptedRequestReference = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/lose-response", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                calls.incrementAndGet();
                acceptedRequestReference.set(exchange.getRequestHeaders().getFirst("X-Request-Id"));
                // The synthetic OMS accepted the command, then lost the HTTP response.
            }
        });
        server.createContext("/original-result", exchange -> {
            try (exchange) {
                String expectedQuery = "originalRequestReference=" + acceptedRequestReference.get();
                if (!expectedQuery.equals(exchange.getRequestURI().getRawQuery())) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                byte[] body = "synthetic-external-1".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try (var client = new FixtureClient(server.getAddress().getPort())) {
            var result = client.send("/lose-response", body -> {
                throw new AssertionError("A missing response cannot confirm business acceptance");
            });
            assertEquals(OperationStatus.UNKNOWN, result.status());
            assertEquals(1, calls.get());
            assertEquals(result.request().requestReference(), acceptedRequestReference.get());
            var queried = client.queryOriginal("/original-result", result.request());
            assertEquals(OperationStatus.SUCCEEDED, queried.status());
            assertEquals("synthetic-external-1", queried.externalOperationId());
            assertEquals(1, calls.get());
        } finally {
            server.stop(0);
        }
    }

}
