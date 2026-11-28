package com.deepcommerce.addrtencentadapter.adapter;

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
 * Tencent Map Address resolution adapter.
 */
@Slf4j
@Component
public class TencentAddressAdapter extends BaseHttpAdapter {

    private final String apiKey;

    public TencentAddressAdapter(WebClient.Builder webClientBuilder,
                                 CircuitBreakerRegistry cbRegistry,
                                 RetryRegistry retryRegistry,
                                 TimeLimiterRegistry tlRegistry,
                                 @Value("${adapter.tencent.base-url:https://apis.map.qq.com}") String baseUrl,
                                 @Value("${adapter.tencent.api-key:}") String apiKey) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
        this.apiKey = apiKey;
    }

    @Override
    protected String adapterName() {
        return "tencent_addr";
    }

    public String geocode(String address) {
        log.info("[TencentAddr] geocode {}", address);
        return execute("geocode", () -> {
            return getJson("/ws/geocoder/v1", Map.of("address", address, "key", apiKey))
                    
                    .block();
        });
    }

    public String reverseGeocode(String lat, String lng) {
        log.info("[TencentAddr] reverseGeocode {}, {}", lat, lng);
        return execute("reverseGeocode", () -> {
            return getJson("/ws/geocoder/v1", Map.of("location", lat + "," + lng, "key", apiKey))
                    
                    .block();
        });
    }

    public String suggest(String keyword) {
        log.info("[TencentAddr] suggest {}", keyword);
        return execute("suggest", () -> {
            return getJson("/ws/place/v1/suggestion", Map.of("keyword", keyword, "key", apiKey))
                    
                    .block();
        });
    }
}
