package com.deepcommerce.payalipayadapter.adapter;

import com.deepcommerce.adapterframework.http.BaseHttpAdapter;
import com.deepcommerce.adapterframework.spi.PayAdapter;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@Slf4j
@Component
public class AlipayPayAdapter extends BaseHttpAdapter implements PayAdapter {

    private final String baseUrl;
    private final String appId;
    private final String privateKey;
    private final String alipayPublicKey;
    private final boolean sandbox;

    public AlipayPayAdapter(WebClient.Builder webClientBuilder,
                            CircuitBreakerRegistry cbRegistry,
                            RetryRegistry retryRegistry,
                            TimeLimiterRegistry tlRegistry,
                            @Value("${adapter.alipay.base-url:https://openapi.alipay.com}") String baseUrl,
                            @Value("${adapter.alipay.app-id:}") String appId,
                            @Value("${adapter.alipay.private-key:}") String privateKey,
                            @Value("${adapter.alipay.alipay-public-key:}") String alipayPublicKey,
                            @Value("${adapter.alipay.sandbox:false}") boolean sandbox) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
        this.baseUrl = baseUrl;
        this.appId = appId;
        this.privateKey = privateKey;
        this.alipayPublicKey = alipayPublicKey;
        this.sandbox = sandbox;
    }

    @Override
    public String adapterName() {
        return "alipay";
    }

    @Override
    public String provider() {
        return sandbox ? "alipay-sandbox" : "alipay";
    }

    @Override
    public String createPayment(Object request) {
        log.info("[Alipay] createPayment via {} (sandbox={})", baseUrl, sandbox);
        return execute("createPayment", () -> {
            Map<String, String> params = buildCommonParams("alipay.trade.page.pay");
            params.put("return_url", "https://example.com/return");
            params.put("notify_url", "https://example.com/notify");
            params.put("biz_content", toJson(request));
            params.put("sign", sign(params));

            return postJson("/gateway.do", params)
                    .block();
        });
    }

    @Override
    public String refund(Object request) {
        log.info("[Alipay] refund (sandbox={})", sandbox);
        return execute("refund", () -> {
            Map<String, String> params = buildCommonParams("alipay.trade.refund");
            params.put("biz_content", toJson(request));
            params.put("sign", sign(params));

            return postJson("/gateway.do", params)
                    .block();
        });
    }

    @Override
    public String health() {
        if (appId == null || appId.isBlank()) {
            return "DOWN (missing app-id)";
        }
        if (privateKey == null || privateKey.isBlank()) {
            return "DOWN (missing private-key)";
        }
        String probe = probeHttp("/gateway.do");
        if (probe.startsWith("DOWN")) {
            return probe;
        }
        return "UP (sandbox=" + sandbox + ")";
    }

    private Map<String, String> buildCommonParams(String method) {
        Map<String, String> params = new TreeMap<>();
        params.put("app_id", appId);
        params.put("method", method);
        params.put("format", "JSON");
        params.put("charset", "utf-8");
        params.put("sign_type", "RSA2");
        params.put("timestamp", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        params.put("version", "1.0");
        params.put("notify_url", "https://example.com/notify");
        return params;
    }

    private String sign(Map<String, String> params) {
        if (privateKey == null || privateKey.isBlank()) {
            throw new IllegalStateException("Alipay private key is not configured");
        }
        StringBuilder content = new StringBuilder();
        params.entrySet().stream()
            .filter(entry -> !"sign".equals(entry.getKey())
                && entry.getValue() != null && !entry.getValue().isBlank())
            .sorted(Map.Entry.comparingByKey())
            .forEach(entry -> {
                if (content.length() > 0) {
                    content.append('&');
                }
                content.append(entry.getKey()).append('=').append(entry.getValue());
            });
        try {
            String normalizedKey = privateKey
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");
            byte[] keyBytes = Base64.getDecoder().decode(normalizedKey);
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(keyBytes)));
            signer.update(content.toString().getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signer.sign());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign Alipay request", e);
        }
    }

    @SuppressWarnings("unchecked")
    private String toJson(Object obj) {
        if (obj instanceof String s) return s;
        if (obj instanceof Map) {
            StringBuilder sb = new StringBuilder("{");
            Map<String, Object> map = (Map<String, Object>) obj;
            boolean first = true;
            for (Map.Entry<String, Object> entry : map.entrySet()) {
                if (!first) sb.append(",");
                sb.append("\"").append(entry.getKey()).append("\":\"").append(entry.getValue()).append("\"");
                first = false;
            }
            sb.append("}");
            return sb.toString();
        }
        return "{}";
    }
}
