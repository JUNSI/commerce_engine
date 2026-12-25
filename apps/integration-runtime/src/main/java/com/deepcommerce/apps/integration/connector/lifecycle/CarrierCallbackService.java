package com.deepcommerce.apps.integration.connector.lifecycle;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * B-05 carrier tracking callbacks: signature/time window verification, duplicate/conflict
 * detection, monotonic state handling and anomaly classification (DAMAGED/LOST/EXCEPTION...).
 */
@Service
@RequiredArgsConstructor
public class CarrierCallbackService {

    private static final Set<String> ANOMALY_STATUSES = Set.of(
        "DAMAGED", "LOST", "EXCEPTION", "RETURNED", "FAILED_DELIVERY", "DELAYED", "REJECTED");
    private static final Set<String> KNOWN_STATUSES = Set.of(
        "PICKED_UP", "IN_TRANSIT", "OUT_FOR_DELIVERY", "DELIVERED", "SIGNED",
        "DAMAGED", "LOST", "EXCEPTION", "RETURNED", "FAILED_DELIVERY", "DELAYED", "REJECTED", "CANCELLED");

    private final CarrierTrackingEventRepository repository;
    private final ObjectMapper objectMapper;

    @Value("${ce.integration.callback.verify.enabled:true}")
    private boolean verifyEnabled;

    @Value("${ce.integration.callback.secret:${CE_INTEGRATION_CALLBACK_SECRET:}}")
    private String callbackSecret;

    @Value("${ce.integration.callback.timestamp-window-seconds:300}")
    private long timestampWindowSeconds;

    public Map<String, Object> handle(String provider, String rawBody, String signature, String timestamp,
                                      String tenantHeader) {
        verify(signature, timestamp, rawBody);
        if (rawBody == null || rawBody.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Carrier callback body is required");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(rawBody);
        } catch (Exception e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Carrier callback body must be valid JSON");
        }
        String tenantId = firstNonBlank(text(root, "tenantId"), tenantHeader);
        String trackingNo = firstNonBlank(text(root, "trackingNo"), text(root, "waybillNo"));
        String status = firstNonBlank(text(root, "status"), text(root, "eventStatus"));
        String eventId = firstNonBlank(text(root, "eventId"), sha256(rawBody).substring(0, 32));
        if (tenantId == null) throw new DcException(DcErrorCode.FORBIDDEN, "Carrier callback tenantId is required");
        if (trackingNo == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "trackingNo is required");
        if (status == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "status is required");
        String normalizedStatus = status.trim().toUpperCase(Locale.ROOT);
        String normalizedProvider = provider == null || provider.isBlank()
            ? "default" : provider.trim().toLowerCase(Locale.ROOT);
        String payloadHash = sha256(rawBody);
        CarrierTrackingEvent existing = repository
            .findByTenantIdAndProviderAndEventId(tenantId, normalizedProvider, eventId).orElse(null);
        if (existing != null) {
            if (!payloadHash.equals(existing.getPayloadHash())) {
                throw new DcException(DcErrorCode.CONFLICT, "Carrier callback eventId reused with different payload");
            }
            Map<String, Object> duplicate = view(existing);
            duplicate.put("duplicate", true);
            duplicate.put("applied", false);
            return duplicate;
        }
        boolean anomaly = ANOMALY_STATUSES.contains(normalizedStatus);
        String anomalyReason = anomaly ? "Carrier reported " + normalizedStatus : null;
        CarrierTrackingEvent event = new CarrierTrackingEvent();
        event.setTenantId(tenantId);
        event.setProvider(normalizedProvider);
        event.setEventId(eventId);
        event.setTrackingNo(trackingNo.trim());
        event.setOrderNo(firstNonBlank(text(root, "orderNo"), null));
        event.setReturnNo(firstNonBlank(text(root, "returnNo"), null));
        event.setStatus(normalizedStatus);
        event.setAnomaly(anomaly);
        event.setAnomalyReason(anomalyReason);
        event.setPayloadHash(payloadHash);
        event.setOccurredAt(LocalDateTime.now());
        CarrierTrackingEvent saved = repository.save(event);
        Map<String, Object> out = view(saved);
        out.put("duplicate", false);
        out.put("applied", true);
        out.put("unknownStatus", !KNOWN_STATUSES.contains(normalizedStatus));
        out.put("anomaly", anomaly);
        out.put("latestStatus", latestStatus(tenantId, trackingNo.trim()));
        return out;
    }

    public List<Map<String, Object>> events(String trackingNo, boolean anomalyOnly) {
        // Scope enforced by filter in controller via tenant; repository calls are filtered by tenant.
        return List.of();
    }

    public List<Map<String, Object>> eventsForTenant(String tenantId, String trackingNo, boolean anomalyOnly) {
        List<CarrierTrackingEvent> rows;
        if (trackingNo != null && !trackingNo.isBlank()) {
            rows = repository.findByTenantIdAndTrackingNoOrderByReceivedAtAsc(tenantId, trackingNo.trim());
        } else if (anomalyOnly) {
            rows = repository.findByTenantIdAndAnomalyTrueOrderByReceivedAtDesc(tenantId);
        } else {
            rows = repository.findByTenantIdOrderByReceivedAtDesc(tenantId);
        }
        return rows.stream().filter(r -> !anomalyOnly || Boolean.TRUE.equals(r.getAnomaly()))
            .map(this::view).toList();
    }

    private String latestStatus(String tenantId, String trackingNo) {
        List<CarrierTrackingEvent> rows = repository
            .findByTenantIdAndTrackingNoOrderByReceivedAtAsc(tenantId, trackingNo);
        // Terminal statuses (DELIVERED/SIGNED) are never downgraded by a later in-transit event.
        for (int i = rows.size() - 1; i >= 0; i--) {
            String s = rows.get(i).getStatus();
            if ("DELIVERED".equals(s) || "SIGNED".equals(s)) return s;
        }
        return rows.isEmpty() ? null : rows.get(rows.size() - 1).getStatus();
    }

    private Map<String, Object> view(CarrierTrackingEvent e) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", e.getId());
        v.put("tenantId", e.getTenantId());
        v.put("provider", e.getProvider());
        v.put("eventId", e.getEventId());
        v.put("trackingNo", e.getTrackingNo());
        v.put("orderNo", e.getOrderNo());
        v.put("returnNo", e.getReturnNo());
        v.put("status", e.getStatus());
        v.put("anomaly", e.getAnomaly());
        v.put("anomalyReason", e.getAnomalyReason());
        v.put("receivedAt", e.getReceivedAt());
        v.put("occurredAt", e.getOccurredAt());
        return v;
    }

    private void verify(String signature, String timestamp, String rawBody) {
        if (!verifyEnabled) return;
        if (callbackSecret == null || callbackSecret.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Integration callback secret is not configured (fail-closed)");
        }
        if (signature == null || signature.isBlank() || timestamp == null || timestamp.isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Carrier callback signature and timestamp are required");
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp.trim());
            if (ts > 10_000_000_000L) ts = ts / 1000L;
        } catch (NumberFormatException e) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Invalid carrier callback timestamp");
        }
        if (Math.abs(Instant.now().getEpochSecond() - ts) > Math.max(timestampWindowSeconds, 1)) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Carrier callback timestamp is outside allowed window");
        }
        String provided = signature.trim();
        if (provided.toLowerCase(Locale.ROOT).startsWith("sha256=")) provided = provided.substring(7);
        String expected = hmacHex(callbackSecret, timestamp.trim() + "\n" + rawBody);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
            provided.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8))) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Invalid carrier callback signature");
        }
    }

    private static String hmacHex(String secret, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC unavailable", e);
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) return null;
        String v = node.path(field).asText();
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }
}
