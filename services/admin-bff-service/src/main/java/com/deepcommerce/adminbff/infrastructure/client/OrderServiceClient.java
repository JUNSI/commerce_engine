package com.deepcommerce.adminbff.infrastructure.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderServiceClient {
    private final WebClient.Builder webClientBuilder;

    @Value("${service.order.url:http://order-service:8081}")
    private String orderServiceUrl;

    private WebClient getClient() {
        return webClientBuilder.baseUrl(orderServiceUrl).build();
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getOrder(Long id) {
        try {
            return getClient().get()
                    .uri("/api/v1/orders/by-id/{id}", id)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service getOrder: {}", e.getMessage());
            return null;
        }
    }

    public Map<String, Object> listOrders(int page, int size, String status) {
        return listOrders(page, size, status, null);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> listOrders(int page, int size, String status, String search) {
        try {
            return getClient().get()
                    .uri(uriBuilder -> {
                        var builder = uriBuilder.path("/api/v1/orders")
                                .queryParam("page", page)
                                .queryParam("size", size);
                        if (status != null && !status.isEmpty()) {
                            builder.queryParam("status", status);
                        }
                        if (search != null && !search.isEmpty()) {
                            builder.queryParam("search", search);
                        }
                        return builder.build();
                    })
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call commerce runtime listOrders: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> confirmOrder(Long id) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/confirm", id)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service confirmOrder: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> cancelOrder(Long id, String reason) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/cancel", id)
                    .bodyValue(Map.of("reason", reason))
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service cancelOrder: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> createOrder(Map<String, Object> request, String idempotencyKey, String channel) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders")
                    .header("Idempotency-Key", idempotencyKey != null ? idempotencyKey : "admin-" + System.currentTimeMillis())
                    .header("X-Channel", channel != null ? channel : "WEB")
                    .bodyValue(request)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service createOrder: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> payOrder(Long id) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/pay", id)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service payOrder: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> riskDecision(Long id, String decision, String reason) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/risk-decision", id)
                    .bodyValue(Map.of("decision", decision, "reason", reason))
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service riskDecision: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> holdOrder(Long id, String reason) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/hold", id)
                    .bodyValue(Map.of("reason", reason != null ? reason : "Manual hold"))
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service holdOrder: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> releaseHold(Long id) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/release-hold", id)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service releaseHold: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> applyActions(Long id, Map<String, Object> request) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/actions", id)
                    .bodyValue(request)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service applyActions: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> ecomDecision(Long id, String decision, String comment) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/ecom-decision", id)
                    .bodyValue(Map.of("decision", decision, "comment", comment))
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service ecomDecision: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> stagedEdit(Long id, Map<String, Object> request) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/staged-edit", id)
                    .bodyValue(request)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service stagedEdit: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> checkReplacementEligible(Long id) {
        try {
            return getClient().get()
                    .uri("/api/v1/orders/{id}/replacement/eligible", id)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service checkReplacementEligible: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> onOmsAllocated(Long id) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/allocated", id)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service onOmsAllocated: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> onLogisticsShipped(Long id, String trackingNo) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/shipped", id)
                    .bodyValue(Map.of("trackingNo", trackingNo != null ? trackingNo : "UNKNOWN"))
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service onLogisticsShipped: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> onLogisticsDelivered(Long id) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/delivered", id)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service onLogisticsDelivered: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> onOrderCompleted(Long id) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/completed", id)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service onOrderCompleted: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> createReturn(Long id, Map<String, Object> request) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/returns", id)
                    .bodyValue(request)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service createReturn: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> auditReturn(Long id, String decision) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/returns/{id}/audit", id)
                    .bodyValue(Map.of("decision", decision != null ? decision : "approved"))
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service auditReturn: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> resetReturn(Long id) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/returns/{id}/reset", id)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service resetReturn: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> createReplacement(Long id, Map<String, Object> request) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/replacement", id)
                    .bodyValue(request)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service createReplacement: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> createReship(Long id, Map<String, Object> request) {
        try {
            return getClient().post()
                    .uri("/api/v1/orders/{id}/reship", id)
                    .bodyValue(request)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service createReship: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> orderSummary() {
        try {
            return getClient().get()
                    .uri("/api/v1/orders/summary")
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call commerce runtime order summary: {}", e.getMessage());
            return null;
        }
    }
}
