package com.deepcommerce.tmalladapter.adapter;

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
public class TmallAdapter extends BaseHttpAdapter implements OmsAdapter {

    private final String baseUrl;

    public TmallAdapter(WebClient.Builder webClientBuilder,
                        CircuitBreakerRegistry cbRegistry,
                        RetryRegistry retryRegistry,
                        TimeLimiterRegistry tlRegistry,
                        @Value("${adapter.tmall.base-url:https://eco.taobao.com}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
        this.baseUrl = baseUrl;
    }

    @Override
    protected String adapterName() {
        return "tmall";
    }

    @Override
    public String vendor() {
        return "tmall";
    }

    @Override
    public String handoff(Map<String, Object> order) {
        log.info("[Tmall] handoff order {}", order.get("orderNo"));
        return execute("handoff", () -> {
            return postJson("/router/rest", order)
                    .block();
        });
    }

    @Override
    public String cancel(String orderNo) {
        log.info("[Tmall] cancel {}", orderNo);
        return execute("cancel", () -> {
            return postJson("/router/rest", Map.of("orderNo", orderNo, "method", "taobao.trade.close"))
                    
                    .block();
        });
    }

    @Override
    public String queryStatus(String orderNo) {
        log.info("[Tmall] queryStatus {}", orderNo);
        return execute("queryStatus", () -> {
            return getJson("/router/rest", Map.of("orderNo", orderNo, "method", "taobao.trade.fullinfo.get"))
                    
                    .block();
        });
    }

    @Override
    public String allocate(String orderNo) {
        log.info("[Tmall] allocate {}", orderNo);
        return execute("allocate", () -> {
            return postJson("/router/rest", Map.of("orderNo", orderNo, "method", "taobao.wlb.order.consign"))
                    
                    .block();
        });
    }

    @Override
    public String ship(String orderNo, String trackingNo) {
        log.info("[Tmall] ship {} tracking {}", orderNo, trackingNo);
        return execute("ship", () -> {
            return postJson("/router/rest", Map.of("orderNo", orderNo, "trackingNo", trackingNo, "method", "taobao.logistics.online.send"))
                    
                    .block();
        });
    }

    @Override
    public String returnOrder(String orderNo, String reason) {
        log.info("[Tmall] return {} reason {}", orderNo, reason);
        return execute("returnOrder", () -> {
            return postJson("/router/rest", Map.of("orderNo", orderNo, "reason", reason, "method", "taobao.refund.get"))
                    
                    .block();
        });
    }

    @Override
    public String health() {
        return probeHttp("/router/rest");
    }
}
