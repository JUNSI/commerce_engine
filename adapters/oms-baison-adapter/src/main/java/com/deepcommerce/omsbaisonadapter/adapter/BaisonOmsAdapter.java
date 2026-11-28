package com.deepcommerce.omsbaisonadapter.adapter;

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
public class BaisonOmsAdapter extends BaseHttpAdapter implements OmsAdapter {

    private final String baseUrl;

    public BaisonOmsAdapter(WebClient.Builder webClientBuilder,
                            CircuitBreakerRegistry cbRegistry,
                            RetryRegistry retryRegistry,
                            TimeLimiterRegistry tlRegistry,
                            @Value("${adapter.baison.base-url:http://localhost:9999}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
        this.baseUrl = baseUrl;
    }

    @Override
    protected String adapterName() {
        return "baison";
    }

    @Override
    public String vendor() {
        return "baison";
    }

    @Override
    public String handoff(Map<String, Object> order) {
        log.info("[Baison] handoff order {}", order.get("orderNo"));
        return execute("handoff", () -> {
            return postJson("/api/order/create", order)
                    .block();
        });
    }

    @Override
    public String cancel(String orderNo) {
        log.info("[Baison] cancel {}", orderNo);
        return execute("cancel", () -> {
            return postJson("/api/order/cancel", Map.of("orderNo", orderNo))
                    .block();
        });
    }

    @Override
    public String queryStatus(String orderNo) {
        log.info("[Baison] queryStatus {}", orderNo);
        return execute("queryStatus", () -> {
            return getJson("/api/order/status", Map.of("orderNo", orderNo))
                    .block();
        });
    }

    @Override
    public String allocate(String orderNo) {
        log.info("[Baison] allocate {}", orderNo);
        return execute("allocate", () -> {
            return postJson("/api/order/allocate", Map.of("orderNo", orderNo))
                    .block();
        });
    }

    @Override
    public String ship(String orderNo, String trackingNo) {
        log.info("[Baison] ship {} tracking {}", orderNo, trackingNo);
        return execute("ship", () -> {
            return postJson("/api/order/ship", Map.of("orderNo", orderNo, "trackingNo", trackingNo))
                    .block();
        });
    }

    @Override
    public String returnOrder(String orderNo, String reason) {
        log.info("[Baison] return {} reason {}", orderNo, reason);
        return execute("returnOrder", () -> {
            return postJson("/api/order/return", Map.of("orderNo", orderNo, "reason", reason))
                    .block();
        });
    }

    @Override
    public String health() {
        if (baseUrl == null || baseUrl.isBlank() || baseUrl.startsWith("http://localhost:9999")) {
            return "DOWN (missing base-url)";
        }
        return probeHttp("/api/order/status");
    }
}
