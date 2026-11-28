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
public class InventoryServiceClient {
    private final WebClient.Builder webClientBuilder;

    @Value("${service.inventory.url:http://inventory-service:8083}")
    private String inventoryServiceUrl;

    private WebClient getClient() {
        return webClientBuilder.baseUrl(inventoryServiceUrl).build();
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> listStocks(int page, int size) {
        try {
            return getClient().get()
                    .uri(uriBuilder -> uriBuilder.path("/api/v1/inventorys")
                            .queryParam("page", page)
                            .queryParam("size", size)
                            .build())
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call inventory-service listStocks: {}", e.getMessage());
            return null;
        }
    }
}
