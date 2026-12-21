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

    public List<Map<String, Object>> items(String domain) {
        return itemsWithMetadata(domain);
    }

    /**
     * Returns projection payloads enriched with read-only provenance metadata
     * (_sourceSystem/_sourceId/_version/_syncedAt/_syncStatus) from Integration Runtime.
     */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> itemsWithMetadata(String domain) {
        try {
            Map<String, Object> response = getClient().get()
                .uri("/api/v1/integrations/master-data/{domain}", domain)
                .retrieve()
                .bodyToMono(Map.class)
                .block(java.time.Duration.ofSeconds(8));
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
                if (!(row instanceof Map<?, ?> item)) continue;
                Map<String, Object> payload = new java.util.LinkedHashMap<>();
                if (item.get("payload") instanceof Map<?, ?> rawPayload) {
                    rawPayload.forEach((k, v) -> payload.put(String.valueOf(k), v));
                }
                if (item.get("sourceSystem") != null) payload.put("_sourceSystem", item.get("sourceSystem"));
                if (item.get("sourceId") != null) payload.put("_sourceId", item.get("sourceId"));
                if (item.get("version") != null) payload.put("_version", item.get("version"));
                if (item.get("syncedAt") != null) payload.put("_syncedAt", item.get("syncedAt"));
                if (item.get("syncStatus") != null) payload.put("_syncStatus", item.get("syncStatus"));
                payloads.add(payload);
            }
            return payloads;
        } catch (Exception e) {
            log.warn("Failed to call Integration Runtime master-data projection {}: {}", domain, e.getMessage());
            return null;
        }
    }
}
