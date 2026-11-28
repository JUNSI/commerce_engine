package com.deepcommerce.omssapadapter.adapter;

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
public class SapOmsAdapter extends BaseHttpAdapter implements OmsAdapter {

    private final String baseUrl;

    public SapOmsAdapter(WebClient.Builder webClientBuilder,
                         CircuitBreakerRegistry cbRegistry,
                         RetryRegistry retryRegistry,
                         TimeLimiterRegistry tlRegistry,
                         @Value("${adapter.sap.base-url:http://localhost:9993}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
        this.baseUrl = baseUrl;
    }

    @Override
    protected String adapterName() {
        return "sap";
    }

    @Override
    public String vendor() {
        return "sap";
    }

    @Override
    public String handoff(Map<String, Object> order) {
        log.info("[SAP] handoff order {}", order.get("orderNo"));
        return execute("handoff", () -> {
            return postJson("/api/salesorder/create", order)
                    .block();
        });
    }

    @Override
    public String cancel(String orderNo) {
        log.info("[SAP] cancel {}", orderNo);
        return execute("cancel", () -> {
            return postJson("/api/salesorder/cancel", Map.of("orderNo", orderNo))
                    
                    .block();
        });
    }

    @Override
    public String queryStatus(String orderNo) {
        log.info("[SAP] queryStatus {}", orderNo);
        return execute("queryStatus", () -> {
            return getJson("/api/salesorder/status", Map.of("orderNo", orderNo))
                    
                    .block();
        });
    }

    @Override
    public String allocate(String orderNo) {
        log.info("[SAP] allocate {}", orderNo);
        return execute("allocate", () -> {
            return postJson("/api/salesorder/allocate", Map.of("orderNo", orderNo))
                    
                    .block();
        });
    }

    @Override
    public String ship(String orderNo, String trackingNo) {
        log.info("[SAP] ship {} tracking {}", orderNo, trackingNo);
        return execute("ship", () -> {
            return postJson("/api/salesorder/ship", Map.of("orderNo", orderNo, "trackingNo", trackingNo))
                    
                    .block();
        });
    }

    @Override
    public String returnOrder(String orderNo, String reason) {
        log.info("[SAP] return {} reason {}", orderNo, reason);
        return execute("returnOrder", () -> {
            return postJson("/api/salesorder/return", Map.of("orderNo", orderNo, "reason", reason))
                    
                    .block();
        });
    }

    @Override
    public String health() {
        if (baseUrl == null || baseUrl.isBlank() || baseUrl.startsWith("http://localhost:9993")) {
            return "DOWN (missing base-url)";
        }
        return probeHttp("/api/salesorder/status");
    }
}
