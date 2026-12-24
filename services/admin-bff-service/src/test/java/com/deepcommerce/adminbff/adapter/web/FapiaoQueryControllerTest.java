package com.deepcommerce.adminbff.adapter.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class FapiaoQueryControllerTest {

    private FapiaoQueryController controller(WebClient.Builder builder) {
        FapiaoQueryController controller = new FapiaoQueryController(builder);
        ReflectionTestUtils.setField(controller, "fapiaoServiceUrl", "http://fapiao-service:8092");
        ReflectionTestUtils.setField(controller, "queryTimeoutMs", 1000L);
        return controller;
    }

    private WebClient.Builder builder(org.springframework.web.reactive.function.client.ExchangeFunction fn) {
        return WebClient.builder().exchangeFunction(fn);
    }

    @Test
    void requiresOrderNoOrFapiaoNo() {
        FapiaoQueryController controller = controller(builder(request -> Mono.error(new AssertionError("no call expected"))));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> controller.query(" ", null));
        assertEquals(400, ex.getStatusCode().value());
    }

    @Test
    void queriesFapiaoServiceByOrderNoAndUnwrapsEnvelopeData() {
        AtomicReference<String> requestedUri = new AtomicReference<>();
        WebClient.Builder builder = builder(request -> {
            requestedUri.set(request.url().toString());
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .body("{\"code\":\"200\",\"message\":\"success\",\"data\":[{\"fapiaoNo\":\"FAP-001\",\"orderNo\":\"ORD 001\",\"status\":\"ISSUED\"}]}")
                    .build());
        });
        FapiaoQueryController controller = controller(builder);

        var result = controller.query("ORD 001", null);

        assertEquals(1, result.getData().size());
        assertEquals("FAP-001", result.getData().get(0).get("fapiaoNo"));
        assertTrue(requestedUri.get().startsWith("http://fapiao-service:8092/admin/api/v1/fapiao?"));
        assertTrue(java.net.URLDecoder.decode(requestedUri.get(), java.nio.charset.StandardCharsets.UTF_8).contains("orderNo=ORD 001"), requestedUri.get());
    }

    @Test
    void queriesFapiaoServiceByFapiaoNoAndNormalizesSingleMap() {
        AtomicReference<String> requestedUri = new AtomicReference<>();
        WebClient.Builder builder = builder(request -> {
            requestedUri.set(request.url().toString());
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .body("{\"code\":\"200\",\"message\":\"success\",\"data\":{\"fapiaoNo\":\"FAP-002\",\"status\":\"PENDING\"}}")
                    .build());
        });
        FapiaoQueryController controller = controller(builder);

        var result = controller.query(null, "FAP-002");

        assertEquals(List.of(Map.of("fapiaoNo", "FAP-002", "status", "PENDING")), result.getData());
        assertTrue(requestedUri.get().contains("fapiaoNo=FAP-002"));
    }

    @Test
    void returnsEmptyListWhenFapiaoServiceReportsNotFound() {
        WebClient.Builder builder = builder(request -> Mono.just(ClientResponse.create(HttpStatus.NOT_FOUND)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body("{\"code\":\"NOT_FOUND\",\"message\":\"Fapiao not found\"}")
                .build()));
        FapiaoQueryController controller = controller(builder);

        var result = controller.query("UNKNOWN-ORDER", null);

        assertTrue(result.getData().isEmpty());
    }

    @Test
    void failsClosedWith503WhenFapiaoServiceIsUnavailable() {
        WebClient.Builder builder = builder(request -> Mono.error(new IllegalStateException("connection refused")));
        FapiaoQueryController controller = controller(builder);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> controller.query("ORD-1", null));
        assertEquals(503, ex.getStatusCode().value());
        assertTrue(ex.getReason() != null && ex.getReason().contains("Fapiao service unavailable"), ex.getReason());
    }
}
