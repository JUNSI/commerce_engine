package com.deepcommerce.omswangdiantongadapter.adapter;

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
public class WangdiantongOmsAdapter extends BaseHttpAdapter implements OmsAdapter {

    private final String baseUrl;

    public WangdiantongOmsAdapter(WebClient.Builder webClientBuilder,
                                  CircuitBreakerRegistry cbRegistry,
                                  RetryRegistry retryRegistry,
                                  TimeLimiterRegistry tlRegistry,
                                  @Value("${adapter.wangdiantong.base-url:http://localhost:9995}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
        this.baseUrl = baseUrl;
    }

    @Override
    protected String adapterName() {
        return "wangdiantong";
    }

    @Override
    public String vendor() {
        return "wangdiantong";
    }

    @Override
    public String handoff(Map<String, Object> order) {
        log.info("[Wangdiantong] handoff order {}", order.get("orderNo"));
        return execute("handoff", () -> {
            return postJson("/api/trades/sales_push.php", order)
                    .block();
        });
    }

    @Override
    public String cancel(String orderNo) {
        log.info("[Wangdiantong] cancel {}", orderNo);
        return execute("cancel", () -> {
            return postJson("/api/trades/sales_push.php", Map.of("orderNo", orderNo, "op", "cancel"))
                    
                    .block();
        });
    }

    @Override
    public String queryStatus(String orderNo) {
        log.info("[Wangdiantong] queryStatus {}", orderNo);
        return execute("queryStatus", () -> {
            return getJson("/api/trades/sales_query.php", Map.of("orderNo", orderNo))
                    
                    .block();
        });
    }

    @Override
    public String allocate(String orderNo) {
        log.info("[Wangdiantong] allocate {}", orderNo);
        return execute("allocate", () -> {
            return postJson("/api/trades/sales_push.php", Map.of("orderNo", orderNo, "op", "allocate"))
                    
                    .block();
        });
    }

    @Override
    public String ship(String orderNo, String trackingNo) {
        log.info("[Wangdiantong] ship {} tracking {}", orderNo, trackingNo);
        return execute("ship", () -> {
            return postJson("/api/logistics/online_send.php", Map.of("orderNo", orderNo, "trackingNo", trackingNo))
                    
                    .block();
        });
    }

    @Override
    public String returnOrder(String orderNo, String reason) {
        log.info("[Wangdiantong] return {} reason {}", orderNo, reason);
        return execute("returnOrder", () -> {
            return postJson("/api/refund/refund_query.php", Map.of("orderNo", orderNo, "reason", reason))
                    
                    .block();
        });
    }

    @Override
    public String health() {
        if (baseUrl == null || baseUrl.isBlank() || baseUrl.startsWith("http://localhost:9995")) {
            return "DOWN (missing base-url)";
        }
        return probeHttp("/api/trades/sales_push.php");
    }
}
