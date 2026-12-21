package com.deepcommerce.adminbff.infrastructure.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.Map;

/**
 * Read/write proxy to Commerce Runtime owned RMA APIs (/api/v1/returns). Admin BFF keeps
 * no local return/refund domain writes; when enabled this client is the single path to the
 * Commerce Runtime orchestrator, while Authorization and X-CE-* scope headers are forwarded
 * by the shared WebClient filter.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RmaRuntimeClient {
    private final WebClient.Builder webClientBuilder;

    @Value("${service.order.url:http://commerce-runtime:8080}")
    private String commerceUrl;

    private WebClient getClient() {
        return webClientBuilder.baseUrl(commerceUrl).build();
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> list(int page, int size, String status, String orderNo, String search) {
        return get(uriBuilder -> {
            var builder = uriBuilder.path("/api/v1/returns")
                .queryParam("page", page)
                .queryParam("size", size);
            if (status != null && !status.isBlank()) builder.queryParam("status", status);
            if (orderNo != null && !orderNo.isBlank()) builder.queryParam("orderNo", orderNo);
            if (search != null && !search.isBlank()) builder.queryParam("search", search);
            return builder.build();
        });
    }

    public Map<String, Object> summary() {
        return get(uriBuilder -> uriBuilder.path("/api/v1/returns/summary").build());
    }

    public Map<String, Object> getByReturnNo(String returnNo) {
        return get(uriBuilder -> uriBuilder.path("/api/v1/returns/{returnNo}").build(returnNo));
    }

    public Map<String, Object> byOrder(String orderNo) {
        return get(uriBuilder -> uriBuilder.path("/api/v1/returns/order/{orderNo}").build(orderNo));
    }

    public Map<String, Object> create(Map<String, Object> body) {
        return post(uriBuilder -> uriBuilder.path("/api/v1/returns").build(), body);
    }

    public Map<String, Object> approve(Long id) {
        return post(uriBuilder -> uriBuilder.path("/api/v1/returns/{id}/approve").build(id), Map.of());
    }

    public Map<String, Object> reject(Long id, String reason) {
        return post(uriBuilder -> uriBuilder.path("/api/v1/returns/{id}/reject").build(id),
            reason == null ? Map.of() : Map.of("reason", reason));
    }

    public Map<String, Object> schedulePickup(Long id, String trackingNo) {
        return post(uriBuilder -> uriBuilder.path("/api/v1/returns/{id}/schedule-pickup").build(id),
            trackingNo == null ? Map.of() : Map.of("trackingNo", trackingNo));
    }

    public Map<String, Object> receive(Long id) {
        return post(uriBuilder -> uriBuilder.path("/api/v1/returns/{id}/receive").build(id), Map.of());
    }

    public Map<String, Object> inspect(Long id, String result, String note) {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        if (result != null) body.put("result", result);
        if (note != null) body.put("note", note);
        return post(uriBuilder -> uriBuilder.path("/api/v1/returns/{id}/inspect").build(id), body);
    }

    public Map<String, Object> refund(Long id, String simulateResult) {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        if (simulateResult != null && !simulateResult.isBlank()) body.put("simulateResult", simulateResult);
        return post(uriBuilder -> uriBuilder.path("/api/v1/returns/{id}/refund").build(id), body);
    }

    public Map<String, Object> queryRefund(Long id, String queryResult) {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        if (queryResult != null && !queryResult.isBlank()) body.put("queryResult", queryResult);
        return post(uriBuilder -> uriBuilder.path("/api/v1/returns/{id}/query-refund").build(id), body);
    }

    public Map<String, Object> close(Long id) {
        return post(uriBuilder -> uriBuilder.path("/api/v1/returns/{id}/close").build(id), Map.of());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> get(java.util.function.Function<org.springframework.web.util.UriBuilder,
        java.net.URI> uriFunction) {
        try {
            Map<String, Object> response = getClient().get()
                .uri(uriFunction)
                .retrieve()
                .bodyToMono(Map.class)
                .block(Duration.ofSeconds(8));
            return unwrap(response);
        } catch (WebClientResponseException e) {
            throw mapHttpError(e);
        } catch (Exception e) {
            log.warn("Failed to call Commerce Runtime RMA API: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> post(java.util.function.Function<org.springframework.web.util.UriBuilder,
        java.net.URI> uriFunction, Object body) {
        try {
            Map<String, Object> response = getClient().post()
                .uri(uriFunction)
                .bodyValue(body == null ? Map.of() : body)
                .retrieve()
                .bodyToMono(Map.class)
                .block(Duration.ofSeconds(10));
            return unwrap(response);
        } catch (WebClientResponseException e) {
            throw mapHttpError(e);
        } catch (Exception e) {
            log.warn("Failed to call Commerce Runtime RMA API: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> unwrap(Map<String, Object> response) {
        if (response == null) return null;
        Object data = response.get("data");
        if (data instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return response;
    }

    private ResponseStatusException mapHttpError(WebClientResponseException e) {
        HttpStatus status = HttpStatus.resolve(e.getStatusCode().value());
        String message = "Commerce Runtime RMA request failed with HTTP " + e.getStatusCode().value();
        try {
            String body = e.getResponseBodyAsString();
            if (body != null && body.contains("\"message\"")) {
                int idx = body.indexOf("\"message\"");
                int start = body.indexOf('"', idx + 9);
                if (start >= 0) {
                    int end = body.indexOf('"', start + 1);
                    if (end > start) message = body.substring(start + 1, end);
                }
            }
        } catch (Exception ignored) {
            // keep generic message
        }
        return new ResponseStatusException(status != null ? status : HttpStatus.BAD_GATEWAY, message);
    }
}
