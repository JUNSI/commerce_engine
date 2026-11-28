package com.deepcommerce.logisfadapter.adapter;

import com.deepcommerce.adapterframework.http.BaseHttpAdapter;
import com.deepcommerce.adapterframework.spi.LogiAdapter;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;

@Slf4j
@Component
public class SfLogiAdapter extends BaseHttpAdapter implements LogiAdapter {

    private final String baseUrl;

    public SfLogiAdapter(WebClient.Builder webClientBuilder,
                         CircuitBreakerRegistry cbRegistry,
                         RetryRegistry retryRegistry,
                         TimeLimiterRegistry tlRegistry,
                         @Value("${adapter.sf.base-url:http://localhost:9998}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
        this.baseUrl = baseUrl;
    }

    @Override
    protected String adapterName() {
        return "sf";
    }

    @Override
    public String provider() {
        return "sf";
    }

    @Override
    public String createWaybill(Object request) {
        log.info("[SF] createWaybill");
        return execute("createWaybill", () -> {
            return postJson("/api/waybill/create", request)
                    .block();
        });
    }

    @Override
    public String queryTracking(String trackingNo) {
        log.info("[SF] queryTracking {}", trackingNo);
        return execute("queryTracking", () -> {
            return getJson("/api/waybill/query", Map.of("trackingNo", trackingNo))
                    .block();
        });
    }

    @Override
    public String cancelWaybill(String waybillNo) {
        log.info("[SF] cancelWaybill {}", waybillNo);
        return execute("cancelWaybill", () -> {
            return postJson("/api/waybill/cancel", Map.of("waybillNo", waybillNo))
                    .block();
        });
    }

    @Override
    public String health() {
        if (baseUrl == null || baseUrl.isBlank() || baseUrl.startsWith("http://localhost:9998")) {
            return "DOWN (missing base-url)";
        }
        return probeHttp("/api/waybill/query");
    }
}
