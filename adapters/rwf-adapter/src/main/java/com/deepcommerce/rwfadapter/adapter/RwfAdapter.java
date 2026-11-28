package com.deepcommerce.rwfadapter.adapter;

import com.deepcommerce.adapterframework.http.BaseHttpAdapter;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;

/**
 * RWF (Richemont Watch Finder) product data adapter.
 */
@Slf4j
@Component
public class RwfAdapter extends BaseHttpAdapter {

    public RwfAdapter(WebClient.Builder webClientBuilder,
                      CircuitBreakerRegistry cbRegistry,
                      RetryRegistry retryRegistry,
                      TimeLimiterRegistry tlRegistry,
                      @Value("${adapter.rwf.base-url:https://api.rwf.richemont.com}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
    }

    @Override
    protected String adapterName() {
        return "rwf";
    }

    public String getProductDetail(String sku) {
        log.info("[RWF] getProductDetail {}", sku);
        return execute("getProductDetail", () -> {
            return getJson("/api/products/" + sku, Map.of())
                    
                    .block();
        });
    }

    public String syncInventory(String boutiqueCode, Map<String, Object> stock) {
        log.info("[RWF] syncInventory {}", boutiqueCode);
        return execute("syncInventory", () -> {
            return postJson("/api/inventory/sync", stock)
                    
                    .block();
        });
    }
}
