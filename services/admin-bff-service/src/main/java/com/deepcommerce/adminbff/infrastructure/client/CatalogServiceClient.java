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
public class CatalogServiceClient {
    private final WebClient.Builder webClientBuilder;

    @Value("${service.catalog.url:http://catalog-service:8085}")
    private String catalogServiceUrl;

    private WebClient getClient() {
        return webClientBuilder.baseUrl(catalogServiceUrl).build();
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> listProducts(int page, int size) {
        try {
            return getClient().get()
                    .uri(uriBuilder -> uriBuilder.path("/api/v1/products")
                            .queryParam("page", page).queryParam("size", size).build())
                    .retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call catalog-service listProducts: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getProduct(Long id) {
        try {
            return getClient().get().uri("/api/v1/products/{id}", id).retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call catalog-service getProduct: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> createProduct(Map<String, Object> request) {
        try {
            return getClient().post().uri("/api/v1/products").bodyValue(request).retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call catalog-service createProduct: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> searchProducts(String name, String category, String brand) {
        try {
            return getClient().get()
                    .uri(uriBuilder -> {
                        var b = uriBuilder.path("/api/v1/products/search");
                        if (name != null) b.queryParam("name", name);
                        if (category != null) b.queryParam("category", category);
                        if (brand != null) b.queryParam("brand", brand);
                        return b.build();
                    })
                    .retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call catalog-service searchProducts: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> updateProduct(Long id, Map<String, Object> request) {
        try {
            return getClient().put().uri("/api/v1/products/{id}", id).bodyValue(request).retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call catalog-service updateProduct: {}", e.getMessage());
            return null;
        }
    }

    public void deleteProduct(Long id) {
        try {
            getClient().delete().uri("/api/v1/products/{id}", id).retrieve().toBodilessEntity().block();
        } catch (Exception e) {
            log.warn("Failed to call catalog-service deleteProduct: {}", e.getMessage());
        }
    }
}
