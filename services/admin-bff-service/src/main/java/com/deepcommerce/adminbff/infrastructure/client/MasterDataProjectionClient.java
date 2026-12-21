package com.deepcommerce.adminbff.infrastructure.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Read-only client for Integration Runtime external master-data projections
 * (SAP/CRM/OMS). The owning system remains authoritative; admin-bff only maps
 * projection payloads into read-only DTOs for the Business Operations pages.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MasterDataProjectionClient {
    private final WebClient.Builder webClientBuilder;

    @Value("${service.integration.url:http://integration-runtime:8080}")
    private String integrationUrl;

    private WebClient getClient() {
        return webClientBuilder.baseUrl(integrationUrl).build();
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> items(String domain) {
        try {
            Map<String, Object> response = getClient().get()
                .uri("/api/v1/integrations/master-data/{domain}", domain)
                .retrieve()
                .bodyToMono(Map.class)
                .block();
            if (response == null || response.get("data") == null
                || !(response.get("data") instanceof Map<?, ?> data)) {
                return null;
            }
            Object itemsNode = data.get("items");
            if (!(itemsNode instanceof List<?> rows)) {
                return List.of();
            }
            List<Map<String, Object>> payloads = new ArrayList<>();
            for (Object row : rows) {
                if (row instanceof Map<?, ?> item && item.get("payload") instanceof Map<?, ?> payload) {
                    payloads.add((Map<String, Object>) payload);
                }
            }
            return payloads;
        } catch (Exception e) {
            log.warn("Failed to call Integration Runtime master-data projection {}: {}", domain, e.getMessage());
            return null;
        }
    }
}
