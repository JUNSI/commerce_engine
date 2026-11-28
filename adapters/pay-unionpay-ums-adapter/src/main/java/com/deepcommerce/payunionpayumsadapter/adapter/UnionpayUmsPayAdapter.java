package com.deepcommerce.payunionpayumsadapter.adapter;

import com.deepcommerce.adapterframework.http.BaseHttpAdapter;
import com.deepcommerce.adapterframework.spi.PayAdapter;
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
public class UnionpayUmsPayAdapter extends BaseHttpAdapter implements PayAdapter {

    private final String baseUrl;

    public UnionpayUmsPayAdapter(WebClient.Builder webClientBuilder,
                                 CircuitBreakerRegistry cbRegistry,
                                 RetryRegistry retryRegistry,
                                 TimeLimiterRegistry tlRegistry,
                                 @Value("${adapter.unionpay_ums.base-url:https://qra.95516.com}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
        this.baseUrl = baseUrl;
    }

    @Override
    public String adapterName() {
        return "unionpay_ums";
    }

    @Override
    public String provider() {
        return "unionpay_ums";
    }

    @Override
    public String createPayment(Object request) {
        log.info("[UnionPayUMS] createPayment via {}", baseUrl);
        return execute("createPayment", () -> {
            return postJson("/pay/openapi", request)
                    .block();
        });
    }

    @Override
    public String refund(Object request) {
        log.info("[UnionPayUMS] refund");
        return execute("refund", () -> {
            return postJson("/pay/openapi", request)
                    
                    .block();
        });
    }

    @Override
    public String health() {
        return probeHttp("/pay/openapi");
    }
}
