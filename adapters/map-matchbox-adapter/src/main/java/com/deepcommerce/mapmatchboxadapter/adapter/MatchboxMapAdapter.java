package com.deepcommerce.mapmatchboxadapter.adapter;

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
 * Matchbox indoor positioning / store map adapter.
 */
@Slf4j
@Component
public class MatchboxMapAdapter extends BaseHttpAdapter {

    public MatchboxMapAdapter(WebClient.Builder webClientBuilder,
                              CircuitBreakerRegistry cbRegistry,
                              RetryRegistry retryRegistry,
                              TimeLimiterRegistry tlRegistry,
                              @Value("${adapter.matchbox.base-url:https://api.matchbox.io}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
    }

    @Override
    protected String adapterName() {
        return "matchbox";
    }

    public String getStoreMap(String storeCode) {
        log.info("[Matchbox] getStoreMap {}", storeCode);
        return execute("getStoreMap", () -> {
            return getJson("/api/maps/" + storeCode, Map.of())
                    
                    .block();
        });
    }

    public String locateDevice(String storeCode, String deviceId) {
        log.info("[Matchbox] locateDevice {} {}", storeCode, deviceId);
        return execute("locateDevice", () -> {
            return getJson("/api/locate", Map.of("storeCode", storeCode, "deviceId", deviceId))
                    
                    .block();
        });
    }
}
