package com.deepcommerce.swseadapter.adapter;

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
 * SWSE (Salesforce Service Cloud) customer service adapter.
 */
@Slf4j
@Component
public class SwseAdapter extends BaseHttpAdapter {

    public SwseAdapter(WebClient.Builder webClientBuilder,
                       CircuitBreakerRegistry cbRegistry,
                       RetryRegistry retryRegistry,
                       TimeLimiterRegistry tlRegistry,
                       @Value("${adapter.swse.base-url:https://richemont.my.salesforce.com}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
    }

    @Override
    protected String adapterName() {
        return "swse";
    }

    public String createCase(Object request) {
        log.info("[SWSE] createCase");
        return execute("createCase", () -> {
            return postJson("/services/data/v58.0/sobjects/Case", request)
                    
                    .block();
        });
    }

    public String queryCase(String caseNumber) {
        log.info("[SWSE] queryCase {}", caseNumber);
        return execute("queryCase", () -> {
            return getJson("/services/data/v58.0/query", Map.of("q", "SELECT Id FROM Case WHERE CaseNumber='" + caseNumber + "'"))
                    
                    .block();
        });
    }
}
