package com.deepcommerce.paywechatadapter.adapter;

import com.deepcommerce.adapterframework.http.BaseHttpAdapter;
import com.deepcommerce.adapterframework.spi.PayAdapter;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
public class WechatPayAdapter extends BaseHttpAdapter implements PayAdapter {

    private final String baseUrl;
    private final String mchid;
    private final String appid;
    private final String apiV3Key;
    private final boolean sandbox;

    public WechatPayAdapter(WebClient.Builder webClientBuilder,
                            CircuitBreakerRegistry cbRegistry,
                            RetryRegistry retryRegistry,
                            TimeLimiterRegistry tlRegistry,
                            @Value("${adapter.wechat.base-url:https://api.mch.weixin.qq.com}") String baseUrl,
                            @Value("${adapter.wechat.mchid:}") String mchid,
                            @Value("${adapter.wechat.appid:}") String appid,
                            @Value("${adapter.wechat.api-v3-key:}") String apiV3Key,
                            @Value("${adapter.wechat.sandbox:false}") boolean sandbox) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
        this.baseUrl = baseUrl;
        this.mchid = mchid;
        this.appid = appid;
        this.apiV3Key = apiV3Key;
        this.sandbox = sandbox;
    }

    @Override
    public String adapterName() {
        return "wechat";
    }

    @Override
    public String provider() {
        return sandbox ? "wechat-sandbox" : "wechat";
    }

    @Override
    public String createPayment(Object request) {
        log.info("[WeChatPay] createPayment via {} (sandbox={})", baseUrl, sandbox);
        return execute("createPayment", () -> {
            String uri = sandbox ? "/v3/pay/transactions/native" : "/v3/pay/transactions/native";
            Map<String, Object> body = buildRequestBody(request);
            return postJson(uri, body)
                    .block();
        });
    }

    @Override
    public String refund(Object request) {
        log.info("[WeChatPay] refund (sandbox={})", sandbox);
        return execute("refund", () -> {
            String uri = "/v3/refund/domestic/refunds";
            return postJson(uri, request)
                    .block();
        });
    }

    @Override
    public String health() {
        if (mchid == null || mchid.isBlank()) {
            return "DOWN (missing mchid)";
        }
        if (appid == null || appid.isBlank()) {
            return "DOWN (missing appid)";
        }
        String probe = probeHttp("/v3/certificates");
        if (probe.startsWith("DOWN")) {
            return probe;
        }
        return "UP (sandbox=" + sandbox + ")";
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildRequestBody(Object request) {
        Map<String, Object> body;
        if (request instanceof Map) {
            body = new HashMap<>((Map<String, Object>) request);
        } else {
            body = new HashMap<>();
        }
        if (!body.containsKey("mchid")) {
            body.put("mchid", mchid);
        }
        if (!body.containsKey("appid")) {
            body.put("appid", appid);
        }
        if (!body.containsKey("notify_url")) {
            body.put("notify_url", "https://example.com/wechat/notify");
        }
        return body;
    }
}
