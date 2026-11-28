package com.deepcommerce.crmwebpoweradapter.adapter;

import com.deepcommerce.adapterframework.http.BaseHttpAdapter;
import com.deepcommerce.adapterframework.spi.CrmAdapter;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.List;
import java.util.Map;

/**
 * Webpower CRM / email marketing adapter — 生产级实现。
 *
 * <p>支持联系人同步、标签管理、营销活动触发、行为事件追踪。
 */
@Slf4j
@Component
public class WebpowerCrmAdapter extends BaseHttpAdapter implements CrmAdapter {

    private final String baseUrl;

    public WebpowerCrmAdapter(WebClient.Builder webClientBuilder,
                              CircuitBreakerRegistry cbRegistry,
                              RetryRegistry retryRegistry,
                              TimeLimiterRegistry tlRegistry,
                              @Value("${adapter.webpower.base-url:https://api.webpower.eu}") String baseUrl) {
        super(webClientBuilder.baseUrl(baseUrl).build(), cbRegistry, retryRegistry, tlRegistry);
        this.baseUrl = baseUrl;
    }

    @Override
    protected String adapterName() {
        return "webpower";
    }

    @Override
    public String vendor() {
        return "webpower";
    }

    /* ---------- Contact / Customer ---------- */

    @Override
    public String syncContact(String customerId, Map<String, Object> profile) {
        log.info("[Webpower] syncContact customerId={}", customerId);
        return execute("syncContact", () ->
                postJson("/rest/contacts/" + customerId, profile).block()
        );
    }

    @Override
    public String queryContact(String customerId) {
        log.info("[Webpower] queryContact customerId={}", customerId);
        return execute("queryContact", () ->
                getJson("/rest/contacts/" + customerId, Map.of()).block()
        );
    }

    @Override
    public String deleteContact(String customerId) {
        log.info("[Webpower] deleteContact customerId={}", customerId);
        return execute("deleteContact", () ->
                deleteJson("/rest/contacts/" + customerId).block()
        );
    }

    /* ---------- Tag / Segment ---------- */

    @Override
    public String addTags(String customerId, List<String> tags) {
        log.info("[Webpower] addTags customerId={} tags={}", customerId, tags);
        return execute("addTags", () ->
                postJson("/rest/contacts/" + customerId + "/tags", Map.of("tags", tags)).block()
        );
    }

    @Override
    public String removeTags(String customerId, List<String> tags) {
        log.info("[Webpower] removeTags customerId={} tags={}", customerId, tags);
        return execute("removeTags", () ->
                postJson("/rest/contacts/" + customerId + "/tags/remove", Map.of("tags", tags)).block()
        );
    }

    @Override
    public String queryTags(String customerId) {
        log.info("[Webpower] queryTags customerId={}", customerId);
        return execute("queryTags", () ->
                getJson("/rest/contacts/" + customerId + "/tags", Map.of()).block()
        );
    }

    /* ---------- Campaign / Marketing ---------- */

    @Override
    public String sendCampaign(String campaignId, List<String> customerIds, Map<String, Object> content) {
        log.info("[Webpower] sendCampaign campaignId={} recipients={}", campaignId, customerIds.size());
        return execute("sendCampaign", () ->
                postJson("/rest/campaigns/" + campaignId + "/send", Map.of(
                        "recipients", customerIds,
                        "content", content
                )).block()
        );
    }

    /* ---------- Event Tracking ---------- */

    @Override
    public String trackEvent(String customerId, String eventType, Map<String, Object> properties) {
        log.info("[Webpower] trackEvent customerId={} event={}", customerId, eventType);
        return execute("trackEvent", () ->
                postJson("/rest/events", Map.of(
                        "customerId", customerId,
                        "eventType", eventType,
                        "properties", properties,
                        "timestamp", java.time.Instant.now().toString()
                )).block()
        );
    }

    /* ---------- Health ---------- */

    @Override
    public String health() {
        if (baseUrl == null || baseUrl.isBlank() || baseUrl.startsWith("https://api.webpower.eu")) {
            return "DOWN (using default/demo base-url)";
        }
        return probeHttp("/rest/health");
    }
}
