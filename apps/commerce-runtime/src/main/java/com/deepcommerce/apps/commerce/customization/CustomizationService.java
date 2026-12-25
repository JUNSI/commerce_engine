package com.deepcommerce.apps.commerce.customization;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.apps.commerce.fulfillment.CommerceIntegrationClient;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * R2.6 product customization gate. Customization is an optional string key/value map
 * carried by quote requests and quote lines.
 *
 * <p>Fail-closed: {@code ce.customization.enabled=false} (default) rejects any request
 * that carries customization with INVALID_REQUEST "customization module disabled".
 * When enabled, entries are validated and persisted to the quote/line attributes and
 * echoed back in quote and order responses. Price/quantity validation is unchanged.</p>
 */
@Service
public class CustomizationService {

    public static final int MAX_ENTRIES = 20;
    public static final int MAX_KEY_LENGTH = 64;
    public static final int MAX_VALUE_LENGTH = 512;

    @Value("${ce.customization.enabled:false}")
    private boolean enabled;

    @Autowired(required = false)
    private CommerceIntegrationClient integrationClient;

    @Autowired(required = false)
    private CustomizationRequestRepository requestRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    public boolean isEnabled() {
        return enabled;
    }

    public Map<String, Object> externalOptions(String sku) {
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN, "customization module disabled");
        }
        if (sku == null || sku.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "sku is required");
        }
        if (integrationClient == null) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "customization external options client is unavailable");
        }
        TransactionScope scope = TransactionScopeContext.require();
        Map<String, Object> response = integrationClient.omsCustomizationOptions(scope, sku.trim());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sku", sku.trim());
        out.put("options", response.getOrDefault("options", java.util.List.of()));
        out.put("source", "OMS_SPOKE");
        out.put("simulated", false);
        out.put("fetchedAt", response.get("fetchedAt"));
        return out;
    }

    public Map<String, Object> validateSelection(Map<String, Object> body) {
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN, "customization module disabled");
        }
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "customization validation body is required");
        String sku = text(body.get("sku"));
        if (sku == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "sku is required");
        Object rawCustomization = body.get("customization");
        if (!(rawCustomization instanceof Map<?, ?> customMap) || customMap.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "customization must be a non-empty object");
        }
        if (integrationClient == null) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "customization external options client is unavailable");
        }
        TransactionScope scope = TransactionScopeContext.require();
        Map<String, Object> optionsResponse = integrationClient.omsCustomizationOptions(scope, sku);
        Map<String, Map<String, Object>> optionsByCode = new LinkedHashMap<>();
        Object rawOptions = optionsResponse.get("options");
        if (rawOptions instanceof List<?> list) {
            for (Object raw : list) {
                if (raw instanceof Map<?, ?> map) {
                    String code = text(map.get("code"));
                    if (code != null) {
                        Map<String, Object> option = new LinkedHashMap<>();
                        map.forEach((k, v) -> option.put(String.valueOf(k), v));
                        optionsByCode.put(code, option);
                    }
                }
            }
        }
        if (optionsByCode.isEmpty()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "No external customization options configured for sku " + sku);
        }
        Map<String, Object> normalizedCustomization = new LinkedHashMap<>();
        Map<String, Object> selectedOptionDetail = new LinkedHashMap<>();
        BigDecimal optionTotal = BigDecimal.ZERO;
        int leadTimeDays = 0;
        String currency = "CNY";
        for (Map.Entry<?, ?> entry : customMap.entrySet()) {
            String code = String.valueOf(entry.getKey()).trim();
            String value = entry.getValue() == null ? "" : String.valueOf(entry.getValue()).trim();
            Map<String, Object> option = optionsByCode.get(code);
            if (option == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Unknown customization option for sku " + sku + ": " + code);
            }
            if (Boolean.FALSE.equals(option.get("available"))) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Customization option is unavailable: " + code);
            }
            if (value.isEmpty()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Customization option value is required: " + code);
            }
            Object maxLenRaw = option.get("maxLength");
            if (maxLenRaw instanceof Number n && value.length() > n.intValue()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Customization option exceeds maxLength " + n.intValue() + ": " + code);
            }
            if (value.length() > MAX_VALUE_LENGTH) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Customization option exceeds max length: " + code);
            }
            if (option.get("allowedValues") instanceof List<?> allowed && !allowed.isEmpty()) {
                boolean ok = allowed.stream().anyMatch(v -> v != null && value.equals(String.valueOf(v)));
                if (!ok) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "Invalid value for customization option " + code + ": " + value);
                }
            }
            if (option.get("price") instanceof Number price) {
                optionTotal = optionTotal.add(new BigDecimal(price.toString()));
            }
            if (option.get("currency") != null && !String.valueOf(option.get("currency")).isBlank()) {
                currency = String.valueOf(option.get("currency"));
            }
            if (option.get("leadTimeDays") instanceof Number days) {
                leadTimeDays = Math.max(leadTimeDays, days.intValue());
            }
            normalizedCustomization.put(code, value);
            selectedOptionDetail.put(code, option);
        }
        for (Map.Entry<String, Map<String, Object>> entry : optionsByCode.entrySet()) {
            if (Boolean.TRUE.equals(entry.getValue().get("required"))
                && !normalizedCustomization.containsKey(entry.getKey())) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Required customization option is missing: " + entry.getKey());
            }
        }
        List<Map<String, Object>> attachments = validateAttachments(body.get("attachments"));
        String canonical = canonicalCustomization(normalizedCustomization, attachments);
        String contentHash = sha256(canonical);
        String requestNo = "CUST-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT);
        CustomizationRequest request = new CustomizationRequest();
        request.setRequestNo(requestNo);
        request.setTenantId(scope.getTenantId());
        request.setMaisonId(scope.getMaisonId());
        request.setOrderNo(text(body.get("orderNo")));
        request.setSku(sku);
        try {
            request.setCustomizationJson(objectMapper.writeValueAsString(normalizedCustomization));
            request.setAttachmentsJson(attachments.isEmpty() ? null : objectMapper.writeValueAsString(attachments));
            request.setOptionsJson(objectMapper.writeValueAsString(selectedOptionDetail));
        } catch (Exception e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Customization payload is not serializable");
        }
        request.setContentHash(contentHash);
        request.setTotalPrice(optionTotal);
        request.setCurrency(currency);
        request.setLeadTimeDays(leadTimeDays);
        request.setStatus("PREVIEWED");
        if (requestRepository != null) request = requestRepository.save(request);
        Map<String, Object> out = view(request);
        out.put("valid", true);
        out.put("preview", true);
        out.put("options", selectedOptionDetail);
        out.put("attachments", attachments);
        out.put("totalPrice", optionTotal);
        out.put("currency", currency);
        out.put("leadTimeDays", leadTimeDays);
        out.put("contentHash", contentHash);
        return out;
    }

    public Map<String, Object> confirmSelection(Map<String, Object> body) {
        if (!enabled) throw new DcException(DcErrorCode.FORBIDDEN, "customization module disabled");
        TransactionScope scope = TransactionScopeContext.require();
        String requestNo = body == null ? null : text(body.get("requestNo"));
        String contentHash = body == null ? null : text(body.get("contentHash"));
        if (requestNo == null || contentHash == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "requestNo and contentHash are required");
        }
        if (requestRepository == null) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "customization request store unavailable");
        }
        CustomizationRequest request = requestRepository.findByRequestNo(requestNo)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Customization request not found: " + requestNo));
        if (!scope.getTenantId().equals(request.getTenantId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Customization request not found: " + requestNo);
        }
        if (!contentHash.equals(request.getContentHash())) {
            throw new DcException(DcErrorCode.CONFLICT,
                "Customization contentHash mismatch; client tampering or stale preview rejected");
        }
        if ("COMPENSATED".equals(request.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Compensated customization request cannot be confirmed");
        }
        request.setStatus("CONFIRMED");
        request = requestRepository.save(request);
        Map<String, Object> out = view(request);
        out.put("confirmed", true);
        return out;
    }

    public Map<String, Object> getRequest(String requestNo) {
        if (!enabled) throw new DcException(DcErrorCode.FORBIDDEN, "customization module disabled");
        TransactionScope scope = TransactionScopeContext.require();
        if (requestRepository == null) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "customization request store unavailable");
        }
        CustomizationRequest request = requestRepository.findByRequestNo(requestNo)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Customization request not found: " + requestNo));
        if (!scope.getTenantId().equals(request.getTenantId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Customization request not found: " + requestNo);
        }
        return view(request);
    }

    public Map<String, Object> compensate(String requestNo, Map<String, Object> body) {
        if (!enabled) throw new DcException(DcErrorCode.FORBIDDEN, "customization module disabled");
        TransactionScope scope = TransactionScopeContext.require();
        if (requestRepository == null) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "customization request store unavailable");
        }
        CustomizationRequest request = requestRepository.findByRequestNo(requestNo)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Customization request not found: " + requestNo));
        if (!scope.getTenantId().equals(request.getTenantId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Customization request not found: " + requestNo);
        }
        String reason = body == null ? null : firstNonBlank(text(body.get("reason")), "OMS_REJECTED");
        request.setStatus("COMPENSATED");
        request.setFailureReason(reason == null ? "OMS_REJECTED" : reason);
        request = requestRepository.save(request);
        Map<String, Object> out = view(request);
        out.put("compensated", true);
        return out;
    }

    private List<Map<String, Object>> validateAttachments(Object raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (raw == null) return out;
        if (!(raw instanceof List<?> list)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "attachments must be an array");
        }
        if (list.size() > 5) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "customization supports at most 5 attachments");
        }
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "attachment metadata must be an object");
            }
            String fileName = map.get("fileName") == null ? null : String.valueOf(map.get("fileName")).trim();
            String contentType = map.get("contentType") == null ? null : String.valueOf(map.get("contentType")).trim().toLowerCase(Locale.ROOT);
            String checksum = map.get("checksum") == null ? null : String.valueOf(map.get("checksum")).trim();
            long size = map.get("size") instanceof Number n ? n.longValue() : -1;
            if (fileName == null || fileName.isEmpty() || fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "attachment fileName is invalid");
            }
            if (!List.of("image/png", "image/jpeg", "application/pdf").contains(contentType)) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "attachment contentType is not allowed: " + contentType);
            }
            if (size <= 0 || size > 5 * 1024 * 1024) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "attachment size must be between 1 byte and 5 MB");
            }
            if (checksum == null || checksum.isEmpty() || checksum.length() > 128) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "attachment checksum is required");
            }
            Map<String, Object> normalized = new LinkedHashMap<>();
            normalized.put("fileName", fileName);
            normalized.put("contentType", contentType);
            normalized.put("size", size);
            normalized.put("checksum", checksum);
            if (map.get("previewUrl") != null) normalized.put("previewUrl", String.valueOf(map.get("previewUrl")));
            out.add(normalized);
        }
        return out;
    }

    private String canonicalCustomization(Map<String, Object> customization, List<Map<String, Object>> attachments) {
        StringBuilder sb = new StringBuilder();
        customization.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e ->
            sb.append(e.getKey()).append('=').append(e.getValue()).append(';'));
        sb.append("attachments=");
        try {
            sb.append(objectMapper.writeValueAsString(attachments));
        } catch (Exception ignored) {
            sb.append(attachments.size());
        }
        return sb.toString();
    }

    private Map<String, Object> view(CustomizationRequest r) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", r.getId());
        v.put("requestNo", r.getRequestNo());
        v.put("tenantId", r.getTenantId());
        v.put("maisonId", r.getMaisonId());
        v.put("orderNo", r.getOrderNo());
        v.put("sku", r.getSku());
        v.put("status", r.getStatus());
        v.put("contentHash", r.getContentHash());
        v.put("customization", readJson(r.getCustomizationJson()));
        v.put("attachments", readJson(r.getAttachmentsJson()));
        v.put("options", readJson(r.getOptionsJson()));
        v.put("totalPrice", r.getTotalPrice());
        v.put("currency", r.getCurrency());
        v.put("leadTimeDays", r.getLeadTimeDays());
        v.put("failureReason", r.getFailureReason());
        v.put("createdAt", r.getCreatedAt());
        v.put("updatedAt", r.getUpdatedAt());
        return v;
    }

    private Object readJson(String json) {
        if (json == null || json.isBlank()) return null;
        try { return objectMapper.readValue(json, Object.class); }
        catch (Exception e) { return null; }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String text(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }

    /**
     * Returns a normalized copy of the customization map, or null when absent.
     * Throws INVALID_REQUEST when the module is disabled but customization was supplied.
     */
    public Map<String, String> requireAllowed(String context, Map<String, String> customization) {
        if (customization == null || customization.isEmpty()) {
            return null;
        }
        if (!enabled) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "customization module disabled");
        }
        if (customization.size() > MAX_ENTRIES) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "customization supports at most " + MAX_ENTRIES + " entries (" + context + ")");
        }
        Map<String, String> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : customization.entrySet()) {
            String key = entry.getKey() == null ? null : entry.getKey().trim();
            if (key == null || key.isEmpty()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "customization keys must not be blank (" + context + ")");
            }
            if (key.length() > MAX_KEY_LENGTH) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "customization key exceeds " + MAX_KEY_LENGTH + " characters (" + context + ")");
            }
            String value = entry.getValue();
            if (value == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "customization values must be strings (" + context + ", key=" + key + ")");
            }
            if (value.length() > MAX_VALUE_LENGTH) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "customization value exceeds " + MAX_VALUE_LENGTH + " characters (" + context + ", key=" + key + ")");
            }
            normalized.put(key, value);
        }
        return normalized;
    }
}
