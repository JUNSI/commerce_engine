package com.deepcommerce.omscustomadapter.adapter;

import com.deepcommerce.adapterframework.http.BaseHttpAdapter;
import com.deepcommerce.adapterframework.spi.OmsAdapter;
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
public class CustomOmsAdapter extends BaseHttpAdapter implements OmsAdapter {

    private final String baseUrl;

    public CustomOmsAdapter(WebClient.Builder webClientBuilder,
                            CircuitBreakerRegistry cbRegistry,
                            RetryRegistry retryRegistry,
                            TimeLimiterRegistry tlRegistry,
                            @Value("${adapter.custom.base-url:http://localhost:9994}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
        this.baseUrl = baseUrl;
    }

    @Override
    protected String adapterName() {
        return "custom";
    }

    @Override
    public String vendor() {
        return "custom";
    }

    @Override
    public String handoff(Map<String, Object> order) {
        log.info("[Custom] handoff order {}", order.get("orderNo"));
        return execute("handoff", () -> {
            return postJson("/api/order/create", order)
                    .block();
        });
    }

    @Override
    public String cancel(String orderNo) {
        log.info("[Custom] cancel {}", orderNo);
        return execute("cancel", () -> {
            return postJson("/api/order/cancel", Map.of("orderNo", orderNo))
                    
                    .block();
        });
    }

    @Override
    public String queryStatus(String orderNo) {
        log.info("[Custom] queryStatus {}", orderNo);
        return execute("queryStatus", () -> {
            return getJson("/api/order/status", Map.of("orderNo", orderNo))
                    
                    .block();
        });
    }

    @Override
    public String allocate(String orderNo) {
        log.info("[Custom] allocate {}", orderNo);
        return execute("allocate", () -> {
            return postJson("/api/order/allocate", Map.of("orderNo", orderNo))
                    
                    .block();
        });
    }

    @Override
    public String ship(String orderNo, String trackingNo) {
        log.info("[Custom] ship {} tracking {}", orderNo, trackingNo);
        return execute("ship", () -> {
            return postJson("/api/order/ship", Map.of("orderNo", orderNo, "trackingNo", trackingNo))
                    
                    .block();
        });
    }

    @Override
    public String returnOrder(String orderNo, String reason) {
        log.info("[Custom] return {} reason {}", orderNo, reason);
        return execute("returnOrder", () -> {
            return postJson("/api/order/return", Map.of("orderNo", orderNo, "reason", reason))
                    
                    .block();
        });
    }

    @Override
    public String health() {
        if (baseUrl == null || baseUrl.isBlank() || baseUrl.startsWith("http://localhost:9994")) {
            return "DOWN (missing base-url)";
        }
        return probeHttp("/api/order/status");
    }
}
