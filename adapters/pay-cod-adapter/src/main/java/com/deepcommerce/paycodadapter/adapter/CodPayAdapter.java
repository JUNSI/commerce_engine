package com.deepcommerce.paycodadapter.adapter;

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
public class CodPayAdapter extends BaseHttpAdapter implements PayAdapter {

    private final String baseUrl;

    public CodPayAdapter(WebClient.Builder webClientBuilder,
                         CircuitBreakerRegistry cbRegistry,
                         RetryRegistry retryRegistry,
                         TimeLimiterRegistry tlRegistry,
                         @Value("${adapter.cod.base-url:http://localhost:9992}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
        this.baseUrl = baseUrl;
    }

    @Override
    public String adapterName() {
        return "cod";
    }

    @Override
    public String provider() {
        return "cod";
    }

    @Override
    public String createPayment(Object request) {
        log.info("[COD] createPayment via {}", baseUrl);
        return execute("createPayment", () -> {
            return postJson("/api/cod/confirm", request)
                    .block();
        });
    }

    @Override
    public String refund(Object request) {
        log.info("[COD] refund");
        return execute("refund", () -> {
            return postJson("/api/cod/refund", request)
                    
                    .block();
        });
    }

    @Override
    public String health() {
        if (baseUrl == null || baseUrl.isBlank() || baseUrl.startsWith("http://localhost:9992")) {
            return "DOWN (missing base-url)";
        }
        return probeHttp("/api/cod/confirm");
    }
}
