package com.deepcommerce.adminbff.infrastructure.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;

/**
 * Read-only client for Payment Runtime reconciliation records. The shared WebClient
 * forwards the signed user token and tenant/workspace headers, so Payment Runtime
 * applies the same tenant/ownership boundary as the calling console user.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReconciliationRuntimeClient {
    private final WebClient.Builder webClientBuilder;

    @Value("${service.payment.url:http://payment-runtime:8080}")
    private String paymentRuntimeUrl;

    @SuppressWarnings("unchecked")
    public Map<String, Object> listRecords(int page, int size, String status, String search) {
        try {
            Map<String, Object> response = webClientBuilder.baseUrl(paymentRuntimeUrl).build()
                .get()
                .uri(uriBuilder -> {
                    var builder = uriBuilder.path("/api/v1/reconciliation/records")
                        .queryParam("page", page)
                        .queryParam("size", size);
                    if (status != null && !status.isBlank()) builder.queryParam("status", status);
                    if (search != null && !search.isBlank()) builder.queryParam("search", search);
                    return builder.build();
                })
                .retrieve()
                .bodyToMono(Map.class)
                .block();
            if (response == null || !(response.get("data") instanceof Map<?, ?> data)) {
                return null;
            }
            return (Map<String, Object>) data;
        } catch (Exception e) {
            log.warn("Failed to call payment-runtime reconciliation records: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> summary() {
        try {
            Map<String, Object> response = webClientBuilder.baseUrl(paymentRuntimeUrl).build()
                .get()
                .uri("/api/v1/reconciliation/summary")
                .retrieve()
                .bodyToMono(Map.class)
                .block();
            if (response == null || !(response.get("data") instanceof Map<?, ?> data)) {
                return null;
            }
            return (Map<String, Object>) data;
        } catch (Exception e) {
            log.warn("Failed to call payment-runtime reconciliation summary: {}", e.getMessage());
            return null;
        }
    }
}
