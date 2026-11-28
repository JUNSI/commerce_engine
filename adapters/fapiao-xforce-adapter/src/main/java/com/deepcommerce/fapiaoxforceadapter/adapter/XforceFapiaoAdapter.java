package com.deepcommerce.fapiaoxforceadapter.adapter;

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
 * XForce electronic fapiao (invoice) adapter.
 */
@Slf4j
@Component
public class XforceFapiaoAdapter extends BaseHttpAdapter {

    public XforceFapiaoAdapter(WebClient.Builder webClientBuilder,
                               CircuitBreakerRegistry cbRegistry,
                               RetryRegistry retryRegistry,
                               TimeLimiterRegistry tlRegistry,
                               @Value("${adapter.xforce_fapiao.base-url:https://fapiao.xforce.cn}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
    }

    @Override
    protected String adapterName() {
        return "xforce_fapiao";
    }

    public String issueFapiao(Object request) {
        log.info("[XForceFapiao] issueFapiao");
        return execute("issueFapiao", () -> {
            return postJson("/api/invoice/issue", request)
                    
                    .block();
        });
    }

    public String queryFapiao(String serialNo) {
        log.info("[XForceFapiao] queryFapiao {}", serialNo);
        return execute("queryFapiao", () -> {
            return getJson("/api/invoice/query", Map.of("serialNo", serialNo))
                    
                    .block();
        });
    }

    public String redFlush(String originalSerialNo, String reason) {
        log.info("[XForceFapiao] redFlush {}", originalSerialNo);
        return execute("redFlush", () -> {
            return postJson("/api/invoice/red", Map.of("originalSerialNo", originalSerialNo, "reason", reason))
                    
                    .block();
        });
    }
}
