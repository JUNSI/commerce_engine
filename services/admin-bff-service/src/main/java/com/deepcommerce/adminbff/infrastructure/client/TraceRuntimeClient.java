package com.deepcommerce.adminbff.infrastructure.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Read-only client for Commerce Runtime transaction trace events (tenant scoped). */
@Slf4j
@Component
@RequiredArgsConstructor
public class TraceRuntimeClient {
    private final WebClient.Builder webClientBuilder;

    @Value("${service.order.url:http://commerce-runtime:8080}")
    private String commerceRuntimeUrl;

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> recent(int limit) {
        try {
            Map<String, Object> response = webClientBuilder.baseUrl(commerceRuntimeUrl).build()
                .get()
                .uri(uriBuilder -> uriBuilder.path("/api/v1/traces/recent")
                    .queryParam("limit", limit).build())
                .retrieve()
                .bodyToMono(Map.class)
                .block();
            if (response == null || !(response.get("data") instanceof Map<?, ?> data)) {
                return null;
            }
            Object events = data.get("events");
            if (!(events instanceof List<?> list)) return List.of();
            List<Map<String, Object>> result = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) result.add((Map<String, Object>) map);
            }
            return result;
        } catch (Exception e) {
            log.warn("Failed to call commerce-runtime trace recent: {}", e.getMessage());
            return null;
        }
    }
}
