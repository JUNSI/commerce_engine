package com.deepcommerce.adminbff.infrastructure.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class CustomerServiceClient {
    private final WebClient.Builder webClientBuilder;

    @Value("${service.customer.url:http://customer-service:8086}")
    private String customerServiceUrl;

    private WebClient getClient() {
        return webClientBuilder.baseUrl(customerServiceUrl).build();
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> listCustomers(int page, int size) {
        try {
            return getClient().get()
                    .uri(uriBuilder -> uriBuilder.path("/api/v1/customers")
                            .queryParam("page", page).queryParam("size", size).build())
                    .retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call customer-service listCustomers: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getCustomer(Long id) {
        try {
            return getClient().get().uri("/api/v1/customers/{id}", id).retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call customer-service getCustomer: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> createCustomer(Map<String, Object> request) {
        try {
            return getClient().post().uri("/api/v1/customers").bodyValue(request).retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call customer-service createCustomer: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> updateCustomer(Long id, Map<String, Object> request) {
        try {
            return getClient().post().uri("/api/v1/customers/{id}", id).bodyValue(request).retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call customer-service updateCustomer: {}", e.getMessage());
            return null;
        }
    }

    public void deleteCustomer(Long id) {
        try {
            getClient().delete().uri("/api/v1/customers/{id}", id).retrieve().toBodilessEntity().block();
        } catch (Exception e) {
            log.warn("Failed to call customer-service deleteCustomer: {}", e.getMessage());
        }
    }
}
