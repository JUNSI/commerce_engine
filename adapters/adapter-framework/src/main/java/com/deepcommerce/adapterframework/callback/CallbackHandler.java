package com.deepcommerce.adapterframework.callback;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxCreationFacts;
import com.deepcommerce.platform.outbox.OutboxEvent;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Abstract callback handler template for all adapter webhooks.
 * Provides tenant validation, IP whitelist, signature verification, tenant-scoped idempotency,
 * audit recording, and outbox enqueue.
 */
@Slf4j
public abstract class CallbackHandler {

    public static final String DEFAULT_SOURCE_SERVICE = "integration-runtime";
    public static final Pattern TENANT_ID_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    private static final int LOCK_STRIPES = 64;
    private static final Object[] KEY_LOCKS = new Object[LOCK_STRIPES];

    static {
        for (int i = 0; i < LOCK_STRIPES; i++) {
            KEY_LOCKS[i] = new Object();
        }
    }

    private final MessageAuditRepository auditRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final IntegrationCallbackRepository callbackRepository;
    private final String sourceService;
    private final boolean tenantRequired;
    private final Clock clock;

    protected CallbackHandler(MessageAuditRepository auditRepository,
                              OutboxEventRepository outboxRepository,
                              ObjectMapper objectMapper) {
        this(auditRepository, outboxRepository, objectMapper, null,
                DEFAULT_SOURCE_SERVICE, true, Clock.systemUTC());
    }

    protected CallbackHandler(MessageAuditRepository auditRepository,
                              OutboxEventRepository outboxRepository,
                              ObjectMapper objectMapper,
                              IntegrationCallbackRepository callbackRepository,
                              String sourceService,
                              boolean tenantRequired,
                              Clock clock) {
        this.auditRepository = auditRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
        this.callbackRepository = callbackRepository;
        this.sourceService = sourceService == null || sourceService.isBlank()
                ? DEFAULT_SOURCE_SERVICE : sourceService;
        this.tenantRequired = tenantRequired;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    protected abstract String vendor();

    protected abstract boolean verifySignature(String body, String signature);

    protected boolean verifySignature(String body, String signature, String timestamp) {
        return verifySignature(body, signature);
    }

    protected abstract Set<String> allowedIps();

    protected abstract String extractBizKey(Map<String, Object> payload);

    protected abstract String mapToEventType(Map<String, Object> payload);

    protected abstract Map<String, Object> normalizePayload(Map<String, Object> payload);

    protected String destination(String eventType) {
        return vendor() + "." + eventType;
    }

    /**
     * Compatibility entry point: resolves tenant from the request ownership/trace scope.
     */
    public void handle(String body, String signature, String remoteIp) {
        String tenantId = TransactionScopeContext.get()
                .map(TransactionScope::getTenantId)
                .or(() -> TraceContext.getTenantId())
                .orElse(null);
        handle(tenantId, body, signature, null, remoteIp);
    }

    /**
     * Tenant-aware entry point. Timestamp is not supplied; implementations that require a signed
     * timestamp should call {@link #handle(String, String, String, String, String)} instead.
     */
    public void handle(String tenantId, String body, String signature, String remoteIp) {
        handle(tenantId, body, signature, null, remoteIp);
    }

    public void handle(String tenantId, String body, String signature, String timestamp, String remoteIp) {
        String effectiveTenant = resolveTenant(tenantId, body);
        if (effectiveTenant == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Tenant id is required");
        }
        String safeBody = body == null ? "" : body;

        // 1. IP whitelist
        Set<String> ips = allowedIps();
        if (ips != null && !ips.isEmpty() && (remoteIp == null || !ips.contains(remoteIp))) {
            auditRejected(effectiveTenant, safeBody, "IP not whitelisted");
            log.warn("Callback from disallowed IP {} for {} tenant={}", remoteIp, vendor(), effectiveTenant);
            throw new DcException(DcErrorCode.INVALID_REQUEST, "IP not whitelisted");
        }

        // 2. Signature verification (must happen before payload parsing)
        if (!verifySignature(safeBody, signature, timestamp)) {
            auditRejected(effectiveTenant, safeBody, "Callback signature verification failed");
            log.warn("Callback signature verification failed for {} tenant={}", vendor(), effectiveTenant);
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid signature");
        }

        // 3. Parse verified payload
        Map<String, Object> payload;
        try {
            payload = objectMapper.readValue(safeBody, new TypeReference<Map<String, Object>>() { });
        } catch (Exception e) {
            auditRejected(effectiveTenant, safeBody, "Invalid callback payload");
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid payload");
        }
        if (payload == null) {
            auditRejected(effectiveTenant, safeBody, "Invalid callback payload");
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid payload");
        }

        String rawBizKey = extractBizKey(payload);
        String bizKey = rawBizKey == null || rawBizKey.isBlank() ? "unknown" : truncate(rawBizKey.trim(), 64);
        String rawEventType = mapToEventType(payload);
        String eventType = rawEventType == null || rawEventType.isBlank()
                ? "callback" : truncate(rawEventType.trim(), 128);
        Map<String, Object> normalized = normalizePayload(payload);
        if (normalized == null) {
            normalized = new LinkedHashMap<>();
        }
        String outboxPayload;
        try {
            outboxPayload = objectMapper.writeValueAsString(normalized);
        } catch (Exception e) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, "Unable to serialize callback payload");
        }

        String payloadHash = sha256Hex(safeBody);
        Object keyLock = lockFor(effectiveTenant + "|" + vendor() + "|" + bizKey + "|" + payloadHash);
        synchronized (keyLock) {
            // Tenant-scoped idempotency check.
            if (callbackRepository != null
                    && callbackRepository.existsByTenantIdAndVendorAndBizKeyAndPayloadHash(
                            effectiveTenant, vendor(), bizKey, payloadHash)) {
                log.info("Duplicate callback ignored for {} tenant={} bizKey={}", vendor(), effectiveTenant, bizKey);
                return;
            }

            LocalDateTime since = LocalDateTime.now(clock).minusHours(24);
            List<MessageAudit> recent = auditRepository
                    .findByTenantIdAndVendorAndDirectionAndCreatedAtAfter(effectiveTenant, vendor(), "IN", since);
            boolean duplicate = recent != null && recent.stream().anyMatch(a ->
                    bizKey.equals(a.getBizKey())
                            && (payloadHash.equals(a.getPayloadHash())
                            || (a.getPayloadHash() == null && safeBody.equals(a.getPayload()))));
            if (duplicate) {
                log.info("Duplicate callback ignored for {} tenant={} bizKey={}", vendor(), effectiveTenant, bizKey);
                return;
            }

            if (callbackRepository != null) {
                IntegrationCallback claim = new IntegrationCallback();
                claim.setTenantId(effectiveTenant);
                claim.setVendor(truncate(vendor(), 64));
                claim.setBizKey(truncate(bizKey, 256));
                claim.setEventType(eventType);
                claim.setPayloadHash(payloadHash);
                claim.setOutcome("ACCEPTED");
                claim.setReceivedAt(LocalDateTime.now(clock));
                try {
                    callbackRepository.saveAndFlush(claim);
                } catch (DataIntegrityViolationException e) {
                    log.info("Concurrent duplicate callback ignored for {} tenant={} bizKey={}",
                            vendor(), effectiveTenant, bizKey);
                    return;
                }
            }

            // Audit IN with tenant and payload hash.
            MessageAudit audit = new MessageAudit();
            audit.setTenantId(effectiveTenant);
            audit.setVendor(vendor());
            audit.setDirection("IN");
            audit.setBizKey(bizKey);
            audit.setOperation(truncate(eventType, 32));
            audit.setPayload(safeBody);
            audit.setPayloadHash(payloadHash);
            audit.setStatus("SUCCESS");
            auditRepository.save(audit);

            // Normalize and enqueue to outbox with tenant/source/event metadata.
            String traceId = TraceContext.getTraceId().orElseGet(TraceContext::getOrCreate);
            OutboxCreationFacts facts = new OutboxCreationFacts(
                    effectiveTenant,
                    sourceService,
                    null,
                    traceId,
                    TraceContext.getReleaseId().orElse(null),
                    TraceContext.getCorrelationId().orElse(null),
                    TraceContext.getChannel().orElse(null),
                    TraceContext.getStoreCode().orElse(null),
                    bizKey
            );
            OutboxEvent event = OutboxEvent.create(
                    facts, eventType, bizKey, eventType, outboxPayload, destination(eventType));
            outboxRepository.save(event);

            log.info("Callback accepted from {} tenant={} bizKey={} event={}",
                    vendor(), effectiveTenant, bizKey, eventType);
        }
    }

    private String resolveTenant(String tenantId, String body) {
        String normalized = tenantId == null ? null : tenantId.trim();
        if (normalized == null || normalized.isEmpty()) {
            if (tenantRequired) {
                auditRejected(null, body == null ? "" : body, "Tenant id is required");
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Tenant id is required");
            }
            return "default";
        }
        if (!TENANT_ID_PATTERN.matcher(normalized).matches()) {
            auditRejected(null, body == null ? "" : body, "Invalid tenant id");
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid tenant id");
        }
        return normalized;
    }

    private void auditRejected(String tenantId, String body, String reason) {
        try {
            String safeBody = body == null ? "" : body;
            MessageAudit audit = new MessageAudit();
            audit.setTenantId(tenantId != null && TENANT_ID_PATTERN.matcher(tenantId).matches() ? tenantId : null);
            audit.setVendor(truncate(vendor(), 64));
            audit.setDirection("IN");
            audit.setBizKey("unverified");
            audit.setOperation("callback_rejected");
            audit.setPayload(safeBody);
            audit.setPayloadHash(sha256Hex(safeBody));
            audit.setStatus("REJECTED");
            audit.setErrorMessage(truncate(reason, 512));
            auditRepository.save(audit);
        } catch (Exception e) {
            log.warn("Failed to persist rejected callback audit for {}: {}", vendor(), e.getMessage());
        }
    }

    private static Object lockFor(String key) {
        return KEY_LOCKS[(key.hashCode() & Integer.MAX_VALUE) % LOCK_STRIPES];
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to compute SHA-256 payload hash", e);
        }
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
