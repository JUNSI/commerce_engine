package com.deepcommerce.saga.application;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Best-effort audit bridge from Saga governance mutations to the unified Admin BFF audit
 * ledger. Configured through the shared internal service token; never blocks governance
 * operations when the audit sink is unavailable.
 */
@Slf4j
@Component
public class SagaAuditPublisher {

    @Value("${ce.saga.audit.enabled:true}")
    private boolean enabled = true;

    @Value("${ce.saga.audit.ingest-url:${adapter.admin-bff.base-url:http://localhost:8104}/internal/audit/events}")
    private String ingestUrl;

    @Value("${ce.saga.governance.internal-token:${CE_INTERNAL_SERVICE_TOKEN:}}")
    private String internalToken;

    private volatile RestTemplate restTemplate;

    public void publish(String action, String sagaType, String actor, String result,
                        Object before, Object after, String traceId) {
        if (!enabled || internalToken == null || internalToken.isBlank()
                || ingestUrl == null || ingestUrl.isBlank()) {
            return;
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("entityType", "SAGA_DEFINITION");
            payload.put("entityId", sagaType == null ? "-" : sagaType);
            payload.put("action", action);
            payload.put("operator", actor == null || actor.isBlank() ? "system" : actor);
            payload.put("result", result == null ? "SUCCESS" : result);
            payload.put("beforeSnapshot", before == null ? null : String.valueOf(before));
            payload.put("afterSnapshot", after == null ? null : String.valueOf(after));
            payload.put("traceId", traceId);
            payload.put("requestPath", "saga-orchestrator:definition-governance");
            RestTemplate client = client();
            client.postForEntity(ingestUrl, new org.springframework.http.HttpEntity<>(payload, headers()), Map.class);
        } catch (Exception e) {
            log.warn("Saga audit publish failed for {} {}: {}", action, sagaType, e.getMessage());
        }
    }

    private org.springframework.http.HttpHeaders headers() {
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        headers.set("X-Internal-Service-Token", internalToken);
        return headers;
    }

    private RestTemplate client() {
        RestTemplate current = restTemplate;
        if (current != null) return current;
        synchronized (this) {
            if (restTemplate != null) return restTemplate;
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(1000);
            factory.setReadTimeout(1500);
            restTemplate = new RestTemplate(factory);
            return restTemplate;
        }
    }
}
