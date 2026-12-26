package com.deepcommerce.adminbff.adapter.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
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
        ReflectionTestUtils.setField(controller, "integrationServiceUrl", "http://integration-runtime:8080");
        ReflectionTestUtils.setField(controller, "queryTimeoutMs", 1000L);
        return controller;
    }

    private WebClient.Builder builder(org.springframework.web.reactive.function.client.ExchangeFunction fn) {
        return WebClient.builder().exchangeFunction(fn);
    }

    @Test
    void requiresOrderNoOrFapiaoNo() {
        FapiaoQueryController controller = controller(builder(request -> Mono.error(new AssertionError("no call expected"))));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.query(" ", null, new MockHttpServletRequest()));
        assertEquals(400, ex.getStatusCode().value());
    }

    @Test
    void queriesActiveIntegrationRuntimeByOrderNoAndMapsLegacyViewFields() {
        AtomicReference<String> requestedUri = new AtomicReference<>();
        AtomicReference<String> authHeader = new AtomicReference<>();
        AtomicReference<String> tenantHeader = new AtomicReference<>();
        WebClient.Builder builder = builder(request -> {
            requestedUri.set(request.url().toString());
            authHeader.set(request.headers().getFirst(HttpHeaders.AUTHORIZATION));
            tenantHeader.set(request.headers().getFirst("X-CE-Tenant-Id"));
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .body("{\"code\":\"200\",\"message\":\"success\",\"data\":[{\"id\":1,\"requestNo\":\"FPREQ-1\",\"orderNo\":\"ORD 001\",\"title\":\"Cartier\",\"amount\":100,\"status\":\"ISSUE_FAILED\",\"providerFapiaoNo\":\"FAP-001\",\"providerReference\":\"SER-1\"}]}")
                    .build());
        });
        FapiaoQueryController controller = controller(builder);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer token");
        request.addHeader("X-CE-Tenant-Id", "maison-a");
        request.addHeader("X-CE-Maison-Id", "maison-a");

        var result = controller.query("ORD 001", null, request);

        assertEquals(1, result.getData().size());
        assertEquals("FAP-001", result.getData().get(0).get("fapiaoNo"));
        assertEquals("FAILED", result.getData().get(0).get("status"));
        assertEquals("SER-1", result.getData().get(0).get("externalSerialNo"));
        assertTrue(requestedUri.get().startsWith("http://integration-runtime:8080/api/v1/integrations/fapiao/requests?"));
        assertTrue(java.net.URLDecoder.decode(requestedUri.get(), java.nio.charset.StandardCharsets.UTF_8).contains("orderNo=ORD 001"), requestedUri.get());
        assertEquals("Bearer token", authHeader.get());
        assertEquals("maison-a", tenantHeader.get());
    }

    @Test
    void queriesByFapiaoNoAndFiltersProviderOrRequestOrSerial() {
        AtomicReference<String> requestedUri = new AtomicReference<>();
        WebClient.Builder builder = builder(request -> {
            requestedUri.set(request.url().toString());
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .body("{\"code\":\"200\",\"message\":\"success\",\"data\":[{\"requestNo\":\"FPREQ-1\",\"providerFapiaoNo\":\"FAP-001\",\"status\":\"ISSUED\"},{\"requestNo\":\"FPREQ-2\",\"providerFapiaoNo\":\"FAP-002\",\"status\":\"APPLIED\"}]}")
                    .build());
        });
        FapiaoQueryController controller = controller(builder);

        var result = controller.query(null, "FAP-002", new MockHttpServletRequest());

        assertEquals(1, result.getData().size());
        assertEquals("FAP-002", result.getData().get(0).get("fapiaoNo"));
        assertEquals("PENDING", result.getData().get(0).get("status"));
        assertTrue(requestedUri.get().startsWith("http://integration-runtime:8080/api/v1/integrations/fapiao/requests"), requestedUri.get());
    }

    @Test
    void returnsEmptyListWhenRuntimeHasNoRows() {
        WebClient.Builder builder = builder(request -> Mono.just(ClientResponse.create(HttpStatus.OK)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body("{\"code\":\"200\",\"message\":\"success\",\"data\":[]}")
                .build()));
        FapiaoQueryController controller = controller(builder);

        var result = controller.query("UNKNOWN-ORDER", null, new MockHttpServletRequest());

        assertTrue(result.getData().isEmpty());
    }

    @Test
    void failsClosedWith503WhenActiveRuntimeIsUnavailable() {
        WebClient.Builder builder = builder(request -> Mono.error(new IllegalStateException("connection refused")));
        FapiaoQueryController controller = controller(builder);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.query("ORD-1", null, new MockHttpServletRequest()));
        assertEquals(503, ex.getStatusCode().value());
        assertTrue(ex.getReason() != null && ex.getReason().contains("Fapiao service unavailable"), ex.getReason());
    }
}
