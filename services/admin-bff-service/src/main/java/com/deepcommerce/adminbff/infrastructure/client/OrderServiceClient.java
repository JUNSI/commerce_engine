package com.deepcommerce.adminbff.infrastructure.client;

import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.codec.DecodingException;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class OrderServiceClient {
    private final WebClient.Builder webClientBuilder;

    @Value("${service.order.url:http://order-service:8081}")
    private String orderServiceUrl;

    private WebClient getClient() {
        return webClientBuilder.clone().baseUrl(orderServiceUrl).build();
    }

    private enum Payload { ORDER, PAGE, ELIGIBILITY }

    private static final ParameterizedTypeReference<Map<String, Object>> ENVELOPE =
            new ParameterizedTypeReference<>() {};

    private static boolean validOrder(Object item) {
        return item instanceof Map<?, ?> order && (order.get("id") instanceof Long || order.get("id") instanceof Integer)
                && order.get("orderNo") instanceof String number && !number.isBlank()
                && order.get("status") instanceof String status && !status.isBlank();
    }

    private static Map<String, Object> send(WebClient.RequestHeadersSpec<?> request, Payload expected) {
        Map<String, Object> result;
        try {
            result = request.retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(), response -> response.createException())
                    .bodyToMono(ENVELOPE).block();
        } catch (WebClientResponseException e) {
            if (e.getStatusCode().is4xxClientError()) {
                throw new ResponseStatusException(e.getStatusCode(), "Order request rejected");
            }
            throw unavailable();
        } catch (WebClientException | DecodingException e) {
            throw unavailable();
        }
        // Result.error may also carry data. Only a typed success can drive BFF side effects.
        if (result == null || !"200".equals(result.get("code")) || !(result.get("data") instanceof Map<?, ?> data)) {
            throw unavailable();
        }
        boolean valid = switch (expected) {
            case ORDER -> validOrder(data);
            case PAGE -> data.get("content") instanceof List<?> rows && rows.stream().allMatch(OrderServiceClient::validOrder)
                    && data.get("totalElements") instanceof Number count && count.longValue() >= rows.size();
            case ELIGIBILITY -> data.get("eligible") instanceof Boolean;
        };
        if (!valid) throw unavailable();
        return result;
    }

    private static Map<String, Object> sameOrder(WebClient.RequestHeadersSpec<?> request, Long id, String status) {
        var result = send(request, Payload.ORDER);
        var order = (Map<?, ?>) result.get("data");
        if (!id.equals(((Number) order.get("id")).longValue())
                || (status != null && !status.equals(order.get("status")))) {
            throw unavailable();
        }
        return result;
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Order service unavailable");
    }

    private static void requireHeader(String value) {
        if (value == null || value.isBlank() || !value.equals(value.strip()) || value.contains(",")
                || value.chars().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid order command headers");
        }
    }

    public Map<String, Object> getOrder(Long id) {
        return sameOrder(getClient().get()
                .uri("/api/v1/orders/{id}", id), id, null);
    }

    public Map<String, Object> listOrders(int page, int size, String status) {
        return send(getClient().get()
                .uri(uriBuilder -> {
                    var builder = uriBuilder.path("/api/v1/orders")
                            .queryParam("page", page)
                            .queryParam("size", size);
                    if (status != null && !status.isEmpty()) {
                        builder.queryParam("status", status);
                    }
                    return builder.build();
                }), Payload.PAGE);
    }

    public Map<String, Object> confirmOrder(Long id) {
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/confirm", id), id, "CONFIRMED");
    }

    public Map<String, Object> cancelOrder(Long id, String reason) {
        if (reason == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing order command field");
        }
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/cancel", id)
                .bodyValue(Map.of("reason", reason)), id, "CANCELLED");
    }

    public Map<String, Object> createOrder(Map<String, Object> request, String idempotencyKey, String channel) {
        requireHeader(idempotencyKey);
        requireHeader(channel);
        return send(getClient().post()
                .uri("/api/v1/orders")
                .header("Idempotency-Key", idempotencyKey)
                .header("X-Channel", channel)
                .bodyValue(request), Payload.ORDER);
    }

    public Map<String, Object> payOrder(Long id) {
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/pay", id), id, "PAID");
    }

    public Map<String, Object> riskDecision(Long id, String decision, String reason) {
        if (decision == null || reason == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing order command field");
        }
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/risk-decision", id)
                .bodyValue(Map.of("decision", decision, "reason", reason)), id, null);
    }

    public Map<String, Object> holdOrder(Long id, String reason) {
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/hold", id)
                .bodyValue(Map.of("reason", reason != null ? reason : "Manual hold")), id, null);
    }

    public Map<String, Object> releaseHold(Long id) {
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/release-hold", id), id, null);
    }

    public Map<String, Object> applyActions(Long id, Map<String, Object> request) {
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/actions", id)
                .bodyValue(request), id, null);
    }

    public Map<String, Object> ecomDecision(Long id, String decision, String comment) {
        if (decision == null || comment == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing order command field");
        }
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/ecom-decision", id)
                .bodyValue(Map.of("decision", decision, "comment", comment)), id, null);
    }

    public Map<String, Object> stagedEdit(Long id, Map<String, Object> request) {
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/staged-edit", id)
                .bodyValue(request), id, null);
    }

    public Map<String, Object> checkReplacementEligible(Long id) {
        return send(getClient().get()
                .uri("/api/v1/orders/{id}/replacement/eligible", id), Payload.ELIGIBILITY);
    }

    public Map<String, Object> onOmsAllocated(Long id) {
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/allocated", id), id, "ALLOCATED");
    }

    public Map<String, Object> onLogisticsShipped(Long id, String trackingNo) {
        if (trackingNo == null || trackingNo.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing tracking number");
        }
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/shipped", id)
                .bodyValue(Map.of("trackingNo", trackingNo)), id, "SHIPPED");
    }

    public Map<String, Object> onLogisticsDelivered(Long id) {
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/delivered", id), id, "DELIVERED");
    }

    public Map<String, Object> onOrderCompleted(Long id) {
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/completed", id), id, "COMPLETED");
    }

    public Map<String, Object> createReturn(Long id, Map<String, Object> request) {
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/{id}/returns", id)
                .bodyValue(request), id, "RETURNING");
    }

    public Map<String, Object> auditReturn(Long id, String decision) {
        if (!"approved".equalsIgnoreCase(decision) && !"rejected".equalsIgnoreCase(decision)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid return decision");
        }
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/returns/{id}/audit", id)
                .bodyValue(Map.of("decision", decision)), id,
                "approved".equalsIgnoreCase(decision) ? "RETURNED" : "COMPLETED");
    }

    public Map<String, Object> resetReturn(Long id) {
        return sameOrder(getClient().post()
                .uri("/api/v1/orders/returns/{id}/reset", id), id, "COMPLETED");
    }

    public Map<String, Object> createReplacement(Long id, Map<String, Object> request) {
        return send(getClient().post()
                .uri("/api/v1/orders/{id}/replacement", id)
                .bodyValue(request), Payload.ORDER);
    }

    public Map<String, Object> createReship(Long id, Map<String, Object> request) {
        return send(getClient().post()
                .uri("/api/v1/orders/{id}/reship", id)
                .bodyValue(request), Payload.ORDER);
    }
}
