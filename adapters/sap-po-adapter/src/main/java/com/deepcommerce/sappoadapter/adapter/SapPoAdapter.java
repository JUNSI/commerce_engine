package com.deepcommerce.sappoadapter.adapter;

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
 * SAP Purchase Order adapter.
 */
@Slf4j
@Component
public class SapPoAdapter extends BaseHttpAdapter {

    public SapPoAdapter(WebClient.Builder webClientBuilder,
                        CircuitBreakerRegistry cbRegistry,
                        RetryRegistry retryRegistry,
                        TimeLimiterRegistry tlRegistry,
                        @Value("${adapter.sap_po.base-url:https://sap-po.richemont.com}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
    }

    @Override
    protected String adapterName() {
        return "sap_po";
    }

    public String createPo(Object request) {
        log.info("[SapPo] createPo");
        return execute("createPo", () -> {
            return postJson("/api/po/create", request)
                    
                    .block();
        });
    }

    public String queryPo(String poNo) {
        log.info("[SapPo] queryPo {}", poNo);
        return execute("queryPo", () -> {
            return getJson("/api/po/query", Map.of("poNo", poNo))
                    
                    .block();
        });
    }
}
