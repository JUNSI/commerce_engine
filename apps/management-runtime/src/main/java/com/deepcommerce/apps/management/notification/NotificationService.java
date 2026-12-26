package com.deepcommerce.apps.management.notification;

import com.deepcommerce.apps.management.consent.ConsentLedgerService;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import com.deepcommerce.platform.metrics.BusinessSloMetrics;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * R2.4 notification capability embedded in the management runtime.
 *
 * <p>Fail-closed gating:</p>
 * <ul>
 *   <li>{@code ce.notification.enabled=false} (default) → sending is forbidden.</li>
 *   <li>enabled but {@code ce.notification.endpoint} unset → DEPENDENCY_UNAVAILABLE.</li>
 *   <li>transport-wired=false → only a {@code PENDING} ledger record is written; a
 *       {@code SENT} status is never synthesized.</li>
 *   <li>transport-wired=true → real provider HTTP call with non-secret credential
 *       reference, timeout/retry, template rendering and consent check; only a provider
 *       2xx response carrying a providerReference marks {@code SENT}; failures are
 *       {@code FAILED} with the reason and can be retried by original notificationNo.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_SENT = "SENT";
    public static final String STATUS_FAILED = "FAILED";

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.-]+)\\s*}}");

    @Data
    public static class SendRequest {
        private String channel;
        private String recipient;
        private String subject;
        private String content;
        private String locale;
        private String referenceNo;
        private String templateCode;
        private Map<String, Object> variables;
    }

    private final NotificationRecordRepository notificationRecordRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final ObjectMapper objectMapper;
    private final Environment environment;

    @Autowired(required = false)
    private ConsentLedgerService consentLedgerService;

    @Autowired(required = false)
    private NotificationTemplateService templateService;

    @Autowired(required = false)
    private BusinessSloMetrics businessSloMetrics;

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(2))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();

    @Value("${ce.notification.enabled:false}")
    private boolean enabled;

    @Value("${ce.notification.endpoint:}")
    private String endpoint;

    @Value("${ce.notification.transport-wired:false}")
    private boolean transportWired;

    @Value("${ce.notification.credential-ref:${CE_NOTIFICATION_CREDENTIAL_REF:}}")
    private String credentialRef;

    @Value("${ce.notification.timeout-ms:2500}")
    private long timeoutMs;

    @Value("${ce.notification.max-retries:1}")
    private int maxRetries;

    @Value("${ce.notification.from:no-reply@commerce-engine.local}")
    private String from;

    public Map<String, Object> send(SendRequest request) {
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN, "notification module disabled");
        }
        if (request == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Notification request is required");
        }
        String channel = trimToNull(request.getChannel());
        String recipient = trimToNull(request.getRecipient());
        if (channel == null || recipient == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Notification channel and recipient are required");
        }
        if (endpoint == null || endpoint.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Notification provider endpoint is not configured (ce.notification.endpoint); refusing to send");
        }
        TransactionScope scope = TransactionScopeContext.get().orElse(null);
        String tenantId = scope == null ? null : trimToNull(scope.getTenantId());
        if ("group".equalsIgnoreCase(tenantId)) {
            tenantId = null;
        }
        String normalizedChannel = channel.toUpperCase(Locale.ROOT);
        String recipientValue = recipient;
        checkConsent(tenantId, normalizedChannel, recipientValue);
        String locale = trimToNull(request.getLocale());
        if (templateService != null && trimToNull(request.getTemplateCode()) != null
            && (trimToNull(request.getSubject()) == null || trimToNull(request.getContent()) == null)) {
            NotificationTemplate template = templateService.findActive(
                tenantId, scope == null ? null : scope.getMaisonId(),
                request.getTemplateCode().trim(), normalizedChannel, locale);
            if (template == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "No active notification template found for " + request.getTemplateCode());
            }
            if (trimToNull(request.getSubject()) == null) request.setSubject(template.getSubjectTemplate());
            if (trimToNull(request.getContent()) == null) request.setContent(template.getContentTemplate());
            if (locale == null) locale = template.getLocale();
            request.setLocale(locale);
        }
        String credential = null;
        if (transportWired) {
            credential = resolveCredential(credentialRef);
            if (credential == null || credential.isBlank()) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Notification provider credential reference is not configured/resolvable (ce.notification.credential-ref)");
            }
        }
        Map<String, Object> variables = request.getVariables() == null ? Map.of() : request.getVariables();
        String subject = render(trimToNull(request.getSubject()), variables);
        String content = render(request.getContent(), variables);
        if (content == null || content.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "notification content or active template is required");
        }

        NotificationRecord record = new NotificationRecord();
        record.setNotificationNo("NTF-" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT));
        record.setTenantId(tenantId);
        record.setMaisonId(scope == null ? null : trimToNull(scope.getMaisonId()));
        record.setChannel(normalizedChannel);
        record.setRecipient(recipientValue);
        record.setSubject(subject);
        record.setContent(content);
        record.setReferenceNo(trimToNull(request.getReferenceNo()));
        record.setTemplateCode(trimToNull(request.getTemplateCode()));
        record.setStatus(STATUS_PENDING);
        record.setAttempts(0);
        record.setCreatedBy(VerifiedIdentityContext.get().map(VerifiedIdentity::subject).orElse("system"));
        NotificationRecord saved = notificationRecordRepository.save(record);
        if (!transportWired) {
            log.info("Notification {} recorded as PENDING (channel={}, tenant={}); transport-wired=false delivery deferred",
                saved.getNotificationNo(), saved.getChannel(), saved.getTenantId());
            return toView(saved);
        }
        deliver(saved, credential);
        return toView(saved);
    }

    public Map<String, Object> retry(String notificationNo) {
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN, "notification module disabled");
        }
        TransactionScope scope = TransactionScopeContext.get().orElse(null);
        String rawTenant = scope == null ? null : trimToNull(scope.getTenantId());
        final String tenantId = "group".equalsIgnoreCase(rawTenant) ? null : rawTenant;
        NotificationRecord record = notificationRecordRepository.findAll().stream()
            .filter(r -> notificationNo != null && notificationNo.equals(r.getNotificationNo()))
            .filter(r -> tenantId == null || tenantId.equals(r.getTenantId()))
            .findFirst()
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Notification not found: " + notificationNo));
        if (STATUS_SENT.equals(record.getStatus())) {
            return toView(record);
        }
        if (endpoint == null || endpoint.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Notification provider endpoint is not configured (ce.notification.endpoint)");
        }
        if (!transportWired) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Notification transport is not wired (ce.notification.transport-wired=false)");
        }
        String credential = resolveCredential(credentialRef);
        if (credential == null || credential.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Notification provider credential reference is not configured/resolvable");
        }
        checkConsent(record.getTenantId(), record.getChannel(), record.getRecipient());
        deliver(record, credential);
        return toView(record);
    }

    private void deliver(NotificationRecord record, String credential) {
        record.setAttempts((record.getAttempts() == null ? 0 : record.getAttempts()) + 1);
        ProviderResult result = callProvider(record, credential);
        if (result.success()) {
            record.setStatus(STATUS_SENT);
            record.setProviderReference(result.providerReference());
            record.setFailureReason(null);
            log.info("Notification {} SENT via provider reference={}",
                record.getNotificationNo(), result.providerReference());
        } else {
            record.setStatus(STATUS_FAILED);
            record.setFailureReason(truncate(result.error(), 500));
            log.warn("Notification {} FAILED: {}", record.getNotificationNo(), result.error());
        }
        notificationRecordRepository.save(record);
        if (businessSloMetrics != null) {
            businessSloMetrics.event("notification", result.success() ? "success" : "failure");
        }
    }

    private ProviderResult callProvider(NotificationRecord record, String credential) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("notificationNo", record.getNotificationNo());
        body.put("channel", record.getChannel());
        body.put("recipient", record.getRecipient());
        body.put("subject", record.getSubject());
        body.put("content", record.getContent());
        body.put("referenceNo", record.getReferenceNo());
        body.put("templateCode", record.getTemplateCode());
        body.put("from", from);
        String json;
        try {
            json = objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            return new ProviderResult(false, null, "Failed to serialize notification payload");
        }
        int attempts = Math.max(0, maxRetries) + 1;
        String lastError = "Notification provider call failed";
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(endpoint.trim()))
                    .timeout(Duration.ofMillis(Math.max(timeoutMs, 100)))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + credential)
                    .header("Idempotency-Key", record.getNotificationNo());
                String traceId = TraceContext.getTraceId().orElse(null);
                if (traceId != null) builder.header(TraceContext.TRACE_ID_HEADER, traceId);
                builder.POST(HttpRequest.BodyPublishers.ofString(json));
                HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    Map<String, Object> parsed = parseMap(response.body());
                    String ref = stringValue(parsed.get("providerReference"));
                    if (ref == null) ref = stringValue(parsed.get("providerReferenceId"));
                    if (ref == null) ref = stringValue(parsed.get("id"));
                    if (ref == null) {
                        return new ProviderResult(false, null,
                            "Provider response did not include a delivery confirmation reference");
                    }
                    return new ProviderResult(true, ref, null);
                }
                lastError = "Provider returned HTTP " + response.statusCode();
                if (response.statusCode() < 500) {
                    return new ProviderResult(false, null, lastError);
                }
            } catch (HttpTimeoutException e) {
                lastError = "Provider request timed out";
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new ProviderResult(false, null, "Provider request interrupted");
            } catch (Exception e) {
                lastError = "Provider call failed: " + e.getClass().getSimpleName();
            }
        }
        return new ProviderResult(false, null, lastError);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseMap(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            Object parsed = objectMapper.readValue(raw, Object.class);
            if (parsed instanceof Map<?, ?> map) {
                Map<String, Object> out = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    out.put(String.valueOf(entry.getKey()), entry.getValue());
                }
                return out;
            }
            return Map.of();
        } catch (Exception e) {
            return Map.of();
        }
    }

    private void checkConsent(String tenantId, String channel, String recipient) {
        NotificationPreference pref = tenantId == null
            ? preferenceRepository.findByTenantIdIsNullAndChannelAndRecipient(channel, recipient).orElse(null)
            : preferenceRepository.findByTenantIdAndChannelAndRecipient(tenantId, channel, recipient).orElse(null);
        if (pref != null && Boolean.FALSE.equals(pref.getOptedIn())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Recipient opted out of " + channel + " notifications");
        }
        if (consentLedgerService != null && tenantId != null
            && consentLedgerService.isWithdrawn(tenantId, channel, recipient, "NOTIFICATION")) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Recipient consent withdrawn for " + channel + " notifications");
        }
    }

    public Map<String, Object> applyReceipt(String notificationNo, String provider, String providerStatus,
                                            String detail, String webhookEventId) {
        if (notificationNo == null || notificationNo.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "notificationNo is required");
        }
        if (providerStatus == null || providerStatus.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "providerStatus is required");
        }
        NotificationRecord record = notificationRecordRepository.findAll().stream()
            .filter(r -> notificationNo.trim().equals(r.getNotificationNo()))
            .findFirst()
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                "Notification not found: " + notificationNo));
        String normalized = providerStatus.trim().toUpperCase(Locale.ROOT);
        record.setProviderStatus(normalized);
        record.setReceiptDetail(truncate(detail, 500));
        if (List.of("DELIVERED", "READ", "CLICKED").contains(normalized)) {
            record.setDeliveredAt(LocalDateTime.now());
        } else if (List.of("BOUNCED", "COMPLAINED", "DELIVERY_FAILED").contains(normalized)) {
            record.setFailureReason("Provider receipt " + normalized + (detail == null ? "" : ": " + detail));
        }
        NotificationRecord saved = notificationRecordRepository.save(record);
        try {
            TraceContext.getOrCreate();
        } catch (Exception ignored) {
            // trace id not required for receipt persistence
        }
        Map<String, Object> out = toView(saved);
        out.put("webhookEventId", webhookEventId);
        out.put("provider", provider);
        return out;
    }

    public Map<String, Object> status() {
        boolean credentialOk = transportWired && resolveCredential(credentialRef) != null;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", enabled);
        out.put("endpointConfigured", endpoint != null && !endpoint.isBlank());
        out.put("transportWired", transportWired);
        out.put("credentialConfigured", credentialOk);
        out.put("readyForDelivery", enabled && endpoint != null && !endpoint.isBlank() && transportWired && credentialOk);
        return out;
    }

    public List<Map<String, Object>> preferences() {
        TransactionScope scope = TransactionScopeContext.get().orElse(null);
        String tenantId = scope == null ? null : trimToNull(scope.getTenantId());
        if ("group".equalsIgnoreCase(tenantId)) tenantId = null;
        List<NotificationPreference> rows = tenantId == null
            ? preferenceRepository.findAll() : preferenceRepository.findByTenantIdOrderByChannelAscRecipientAsc(tenantId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (NotificationPreference row : rows) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", row.getId());
            view.put("tenantId", row.getTenantId());
            view.put("channel", row.getChannel());
            view.put("recipient", row.getRecipient());
            view.put("optedIn", row.getOptedIn());
            view.put("reason", row.getReason());
            view.put("updatedBy", row.getUpdatedBy());
            view.put("updatedAt", row.getUpdatedAt());
            out.add(view);
        }
        return out;
    }

    public Map<String, Object> upsertPreference(String channel, String recipient, Boolean optedIn, String reason) {
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN, "notification module disabled");
        }
        String normalizedChannel = trimToNull(channel);
        String recipientValue = trimToNull(recipient);
        if (normalizedChannel == null || recipientValue == null || optedIn == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "channel, recipient and optedIn are required");
        }
        TransactionScope scope = TransactionScopeContext.get().orElse(null);
        String tenantId = scope == null ? null : trimToNull(scope.getTenantId());
        if ("group".equalsIgnoreCase(tenantId)) tenantId = null;
        String upperChannel = normalizedChannel.toUpperCase(Locale.ROOT);
        NotificationPreference pref = tenantId == null
            ? preferenceRepository.findByTenantIdIsNullAndChannelAndRecipient(upperChannel, recipientValue).orElse(null)
            : preferenceRepository.findByTenantIdAndChannelAndRecipient(tenantId, upperChannel, recipientValue).orElse(null);
        if (pref == null) pref = new NotificationPreference();
        pref.setTenantId(tenantId);
        pref.setChannel(upperChannel);
        pref.setRecipient(recipientValue);
        pref.setOptedIn(optedIn);
        pref.setReason(trimToNull(reason));
        pref.setUpdatedBy(VerifiedIdentityContext.get().map(VerifiedIdentity::subject).orElse("system"));
        NotificationPreference saved = preferenceRepository.save(pref);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", saved.getId());
        view.put("tenantId", saved.getTenantId());
        view.put("channel", saved.getChannel());
        view.put("recipient", saved.getRecipient());
        view.put("optedIn", saved.getOptedIn());
        view.put("reason", saved.getReason());
        return view;
    }

    public PageResult<Map<String, Object>> page(int page, int size) {
        TransactionScope scope = TransactionScopeContext.get().orElse(null);
        String tenantId = scope == null ? null : trimToNull(scope.getTenantId());
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200),
            Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
        Page<NotificationRecord> records = tenantId == null || "group".equalsIgnoreCase(tenantId)
            ? notificationRecordRepository.findAllBy(pageable)
            : notificationRecordRepository.findByTenantId(tenantId, pageable);
        return PageResult.of(records.map(this::toView));
    }

    private Map<String, Object> toView(NotificationRecord record) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", record.getId());
        view.put("notificationNo", record.getNotificationNo());
        view.put("tenantId", record.getTenantId());
        view.put("maisonId", record.getMaisonId());
        view.put("channel", record.getChannel());
        view.put("recipient", record.getRecipient());
        view.put("subject", record.getSubject());
        view.put("content", record.getContent());
        view.put("referenceNo", record.getReferenceNo());
        view.put("templateCode", record.getTemplateCode());
        view.put("status", record.getStatus());
        view.put("failureReason", record.getFailureReason());
        view.put("providerReference", record.getProviderReference());
        view.put("providerStatus", record.getProviderStatus());
        view.put("deliveredAt", record.getDeliveredAt());
        view.put("receiptDetail", record.getReceiptDetail());
        view.put("attempts", record.getAttempts());
        view.put("createdBy", record.getCreatedBy());
        view.put("createdAt", record.getCreatedAt());
        view.put("updatedAt", record.getUpdatedAt());
        return view;
    }

    private static String render(String template, Map<String, Object> variables) {
        if (template == null || variables == null || variables.isEmpty()) return template;
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            Object value = variables.get(matcher.group(1));
            matcher.appendReplacement(sb, Matcher.quoteReplacement(value == null ? "" : String.valueOf(value)));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private String resolveCredential(String ref) {
        if (ref == null || ref.isBlank()) return null;
        String trimmed = ref.trim();
        String name;
        if (trimmed.startsWith("env:")) {
            name = trimmed.substring(4).trim();
            if (name.isEmpty()) return null;
            String value = System.getenv(name);
            if (value == null || value.isBlank()) value = environment.getProperty(name);
            return value;
        }
        if (trimmed.startsWith("config:") || trimmed.startsWith("secret:")) {
            name = trimmed.substring(trimmed.indexOf(':') + 1).trim();
            if (name.isEmpty()) return null;
            return environment.getProperty(name);
        }
        return null;
    }

    private static String stringValue(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record ProviderResult(boolean success, String providerReference, String error) {}
}
