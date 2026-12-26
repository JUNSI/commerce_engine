package com.deepcommerce.omsbaisonadapter.callback;

import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.adapterframework.callback.CallbackHandler;
import com.deepcommerce.adapterframework.callback.CallbackSignatureVerifier;
import com.deepcommerce.adapterframework.callback.IntegrationCallbackRepository;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Concrete Baison OMS callback handler wired into the shared CallbackHandler framework.
 * Signature verification is mandatory by default and fails closed when no secret is configured.
 */
@Component
public class BaisonCallbackHandler extends CallbackHandler {

    private final CallbackSignatureVerifier signatureVerifier;
    private final Set<String> allowedIps;

    public BaisonCallbackHandler(
            MessageAuditRepository auditRepository,
            OutboxEventRepository outboxRepository,
            ObjectMapper objectMapper,
            IntegrationCallbackRepository callbackRepository,
            CallbackSignatureVerifier signatureVerifier,
            @Value("${ce.integration.source-service:${spring.application.name:integration-runtime}}")
            String sourceService,
            @Value("${ce.integration.callback.tenant.enforce:true}") boolean tenantRequired,
            @Value("${ce.integration.callback.baison.allowed-ips:}") String allowedIpsCsv) {
        super(auditRepository, outboxRepository, objectMapper, callbackRepository,
                sourceService, tenantRequired, Clock.systemUTC());
        this.signatureVerifier = signatureVerifier;
        this.allowedIps = parseCsv(allowedIpsCsv);
    }

    @Override
    protected String vendor() {
        return "baison";
    }

    @Override
    protected boolean verifySignature(String body, String signature) {
        return signatureVerifier.verify(body, null, signature);
    }

    @Override
    protected boolean verifySignature(String body, String signature, String timestamp) {
        return signatureVerifier.verify(body, timestamp, signature);
    }

    @Override
    protected Set<String> allowedIps() {
        return allowedIps;
    }

    @Override
    protected String extractBizKey(Map<String, Object> payload) {
        Object value = payload.get("orderNo");
        if (value == null) {
            value = payload.get("orderId");
        }
        if (value == null) {
            value = payload.get("bizKey");
        }
        return value == null ? "unknown" : String.valueOf(value);
    }

    @Override
    protected String mapToEventType(Map<String, Object> payload) {
        return "oms.order.status.updated";
    }

    @Override
    protected Map<String, Object> normalizePayload(Map<String, Object> payload) {
        Map<String, Object> normalized = new LinkedHashMap<>(payload);
        normalized.putIfAbsent("vendor", vendor());
        return normalized;
    }

    @Override
    protected String destination(String eventType) {
        return "integration." + vendor() + "." + eventType;
    }

    private static Set<String> parseCsv(String value) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(ip -> !ip.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }
}
