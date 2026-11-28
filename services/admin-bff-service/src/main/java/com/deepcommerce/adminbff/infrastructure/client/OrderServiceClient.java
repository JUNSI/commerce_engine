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
                    .uri("/api/v1/orders/{id}", id)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service getOrder: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> listOrders(int page, int size, String status) {
        try {
            return getClient().get()
                    .uri(uriBuilder -> {
                        var builder = uriBuilder.path("/api/v1/orders")
                                .queryParam("page", page)
                                .queryParam("size", size);
                        if (status != null && !status.isEmpty()) {
                            builder.queryParam("status", status);
                        }
                        return builder.build();
                    })
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call order-service listOrders: {}", e.getMessage());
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
}
