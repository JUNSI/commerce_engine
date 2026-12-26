package com.deepcommerce.apps.integration.connector.spoke;

import com.deepcommerce.apps.integration.connector.ConnectorOperationEvent;
import com.deepcommerce.apps.integration.connector.ConnectorOperationEventRepository;
import com.deepcommerce.apps.integration.connector.IntegrationAuditBridge;
import com.deepcommerce.apps.integration.connector.IntegrationRequestContext;
import com.deepcommerce.apps.integration.connector.MaisonConnectorBinding;
import com.deepcommerce.apps.integration.connector.MaisonConnectorBindingRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.metrics.BusinessSloMetrics;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Governed external spoke operations (OMS handoff/cancel/modify/status/inventory/preorder/
 * fapiao, CRM identity verification, Carrier address/pickup/tracking). Live mode uses the
 * real HTTP transport and current OMS binding; simulated mode is explicitly labeled and
 * only returned when the simulator is allowed. Group workspaces are rejected.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SpokeOperationsService {

    private final SpokeHttpTransport transport;
    private final SpokeReadinessService readinessService;

    @Autowired(required = false)
    private BusinessSloMetrics businessSloMetrics;

    @Autowired(required = false)
    private MaisonConnectorBindingRepository bindingRepository;

    @Autowired(required = false)
    private ConnectorOperationEventRepository operationEventRepository;

    @Autowired(required = false)
    private IntegrationAuditBridge auditBridge;

    @Value("${ce.integration.simulator.allowed:false}")
    private boolean simulatorAllowed;

    public Map<String, Object> omsHandoff(Map<String, Object> body, String idempotencyKey) {
        requireOrderNo(body, "orderNo");
        requireNonEmptyList(body, "items");
        if (body.containsKey("customization") && body.get("customization") != null) {
            validateCustomization(body.get("customization"));
        }
        Map<String, Object> payload = new LinkedHashMap<>(body);
        if (body.get("customization") instanceof Map<?, ?> customization && !customization.isEmpty()
            && (body.get("customizationContentHash") == null || String.valueOf(body.get("customizationContentHash")).isBlank())) {
            payload.put("customizationContentHash", customizationHash(customization));
        }
        applyScope(payload);
        return invoke("oms", "handoff", "POST", "/orders/handoff", payload, idempotencyKey, true);
    }

    public Map<String, Object> omsCancel(String orderNo, Map<String, Object> body, String idempotencyKey) {
        String no = requirePath(orderNo, "orderNo");
        Map<String, Object> payload = body == null ? new LinkedHashMap<>() : new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("oms", "cancel", "POST", "/orders/" + encode(no) + "/cancel", payload, idempotencyKey, true);
    }

    public Map<String, Object> omsModify(String orderNo, Map<String, Object> body, String idempotencyKey) {
        String no = requirePath(orderNo, "orderNo");
        if (body == null || body.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "modify payload is required");
        }
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("oms", "modify", "POST", "/orders/" + encode(no) + "/modify", payload, idempotencyKey, true);
    }

    public Map<String, Object> omsStatus(String orderNo) {
        String no = requirePath(orderNo, "orderNo");
        return invoke("oms", "status", "GET", "/orders/" + encode(no), null, null, true);
    }

    public Map<String, Object> omsInventorySync(Map<String, Object> body, String idempotencyKey) {
        if (body == null || body.get("sku") == null || String.valueOf(body.get("sku")).isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "sku is required");
        }
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("oms", "inventory-sync", "POST", "/inventory/sync", payload, idempotencyKey, true);
    }

    public Map<String, Object> omsInventoryAvailability(String sku, String nodeCode) {
        String normalized = requirePath(sku, "sku");
        String path = "/inventory/availability?sku=" + encode(normalized);
        if (nodeCode != null && !nodeCode.isBlank()) path += "&nodeCode=" + encode(nodeCode.trim());
        return invoke("oms", "inventory-availability", "GET", path, null, null, true);
    }

    public Map<String, Object> omsInventoryFeed(String since) {
        String path = "/inventory/feed";
        if (since != null && !since.isBlank()) path += "?since=" + encode(since.trim());
        return invoke("oms", "inventory-feed", "GET", path, null, null, true);
    }

    public Map<String, Object> omsInventoryReserve(Map<String, Object> body, String idempotencyKey) {
        requireInventoryFields(body);
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("oms", "inventory-reserve", "POST", "/inventory/reserve", payload, idempotencyKey, true);
    }

    public Map<String, Object> omsInventoryRelease(Map<String, Object> body, String idempotencyKey) {
        if (body == null || (body.get("reservationNo") == null && body.get("orderNo") == null)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "reservationNo or orderNo is required");
        }
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("oms", "inventory-release", "POST", "/inventory/release", payload, idempotencyKey, true);
    }

    public Map<String, Object> omsInventoryConvert(Map<String, Object> body, String idempotencyKey) {
        if (body == null || (body.get("reservationNo") == null && body.get("orderNo") == null)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "reservationNo or orderNo is required");
        }
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("oms", "inventory-convert", "POST", "/inventory/convert", payload, idempotencyKey, true);
    }

    public Map<String, Object> omsInventoryReservationStatus(String reservationNo) {
        String no = requirePath(reservationNo, "reservationNo");
        return invoke("oms", "inventory-reservation-status", "GET",
            "/inventory/reservations/" + encode(no), null, null, true);
    }

    public Map<String, Object> omsInventoryRestock(Map<String, Object> body, String idempotencyKey) {
        if (body == null || body.get("orderNo") == null || String.valueOf(body.get("orderNo")).isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "orderNo is required for restock");
        }
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("oms", "inventory-restock", "POST", "/inventory/restock", payload, idempotencyKey, true);
    }

    public Map<String, Object> omsReturn(String orderNo, Map<String, Object> body, String idempotencyKey) {
        String no = requirePath(orderNo, "orderNo");
        Map<String, Object> payload = body == null ? new LinkedHashMap<>() : new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("oms", "return", "POST", "/orders/" + encode(no) + "/return", payload, idempotencyKey, true);
    }

    public Map<String, Object> omsExchange(String orderNo, Map<String, Object> body, String idempotencyKey) {
        String no = requirePath(orderNo, "orderNo");
        Map<String, Object> payload = body == null ? new LinkedHashMap<>() : new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("oms", "exchange", "POST", "/orders/" + encode(no) + "/exchange", payload, idempotencyKey, true);
    }

    public Map<String, Object> omsPreorder(Map<String, Object> body, String idempotencyKey) {
        if (body == null || body.get("sku") == null || String.valueOf(body.get("sku")).isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "sku is required");
        }
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("oms", "preorder", "POST", "/preorder", payload, idempotencyKey, true);
    }

    public Map<String, Object> omsPreorderCancel(String preorderNo, Map<String, Object> body,
                                                 String idempotencyKey) {
        String no = requirePath(preorderNo, "preorderNo");
        Map<String, Object> payload = body == null ? new LinkedHashMap<>() : new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("oms", "preorder-cancel", "POST", "/preorder/" + encode(no) + "/cancel",
            payload, idempotencyKey, true);
    }

    public Map<String, Object> omsCustomizationOptions(String sku) {
        String normalized = requirePath(sku, "sku");
        TransactionScope scope = TransactionScopeContext.require();
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot query customization options");
        }
        SpokeReadinessService.SpokeSettings settings = readinessService.settings("oms");
        if (!"live".equals(settings.mode())) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Spoke 'oms' is " + settings.mode() + "; customization options require live mode");
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-CE-Tenant-Id", scope.getTenantId());
        if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
        Map<String, Object> result = transport.call("oms", "GET",
            "/customization/options?sku=" + encode(normalized), null, headers, null);
        Map<String, Object> out = new LinkedHashMap<>(result);
        out.put("simulated", false);
        out.put("source", "SPOKE_HTTP:oms");
        out.put("sku", normalized);
        return out;
    }

    public Map<String, Object> omsFapiao(Map<String, Object> body, String idempotencyKey) {
        requireOrderNo(body, "orderNo");
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("oms", "fapiao-passthrough", "POST", "/fapiao", payload, idempotencyKey, true);
    }

    public Map<String, Object> antifraudEvaluate(Map<String, Object> body, String idempotencyKey) {
        if (body == null || body.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "anti-fraud evaluation body is required");
        }
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("antifraud", "risk-evaluate", "POST", "", payload, idempotencyKey, false);
    }

    public Map<String, Object> crmIdentityVerify(Map<String, Object> body, String idempotencyKey) {
        if (body == null || body.get("customerId") == null || String.valueOf(body.get("customerId")).isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "customerId is required");
        }
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("crm", "identity-verify", "POST", "/identity/verify", payload, idempotencyKey, false);
    }

    public Map<String, Object> carrierValidateAddress(Map<String, Object> body, String idempotencyKey) {
        if (body == null || body.get("address") == null || String.valueOf(body.get("address")).isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "address is required");
        }
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("carrier", "address-validate", "POST", "/address/validate", payload, idempotencyKey, false);
    }

    public Map<String, Object> carrierPickup(Map<String, Object> body, String idempotencyKey) {
        if (body == null || body.get("orderNo") == null || String.valueOf(body.get("orderNo")).isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "orderNo is required for pickup booking");
        }
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("carrier", "pickup-booking", "POST", "/pickups", payload, idempotencyKey, false);
    }

    public Map<String, Object> carrierRates(Map<String, Object> body, String idempotencyKey) {
        if (body == null || body.get("address") == null || String.valueOf(body.get("address")).isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "address is required for carrier rate quote");
        }
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("carrier", "rate-quote", "POST", "/rates/quote", payload, idempotencyKey, false);
    }

    public Map<String, Object> carrierCreateLabel(Map<String, Object> body, String idempotencyKey) {
        requireOrderNo(body, "orderNo");
        Map<String, Object> payload = new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("carrier", "label-create", "POST", "/labels", payload, idempotencyKey, false);
    }

    public Map<String, Object> carrierCancelPickup(String bookingNo, Map<String, Object> body,
                                                   String idempotencyKey) {
        String no = requirePath(bookingNo, "bookingNo");
        Map<String, Object> payload = body == null ? new LinkedHashMap<>() : new LinkedHashMap<>(body);
        applyScope(payload);
        return invoke("carrier", "pickup-cancel", "POST", "/pickups/" + encode(no) + "/cancel",
            payload, idempotencyKey, false);
    }

    public Map<String, Object> carrierTracking(String trackingNo) {
        String no = requirePath(trackingNo, "trackingNo");
        return invoke("carrier", "tracking-query", "GET", "/tracking/" + encode(no), null, null, false);
    }

    private Map<String, Object> invoke(String spokeKey, String action, String method, String path,
                                       Map<String, Object> body, String idempotencyKey, boolean oms) {
        TransactionScope scope = TransactionScopeContext.require();
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot invoke commercial external spoke operations");
        }
        SpokeReadinessService.SpokeSettings settings = readinessService.settings(spokeKey);
        if (!"live".equals(settings.mode())) {
            if ("simulated".equals(settings.mode()) && simulatorAllowed) {
                Map<String, Object> simulated = new LinkedHashMap<>();
                simulated.put("simulated", true);
                simulated.put("source", "SPOKE_SIMULATOR:" + spokeKey);
                simulated.put("spoke", spokeKey);
                simulated.put("action", action);
                simulated.put("status", "SIMULATED");
                simulated.put("message", "Simulated " + spokeKey + " operation; no external call was made");
                recordOperation(scope, spokeKey, action, "SKIPPED", true, "simulated", oms);
                return simulated;
            }
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Spoke '" + spokeKey + "' is " + settings.mode()
                    + "; enable live mode with endpoint, credential-ref and transport-wired to perform " + action);
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-CE-Tenant-Id", scope.getTenantId());
        if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
        String effectiveIdempotency = idempotencyKey == null || idempotencyKey.isBlank()
            ? (body != null && body.get("idempotencyKey") != null ? String.valueOf(body.get("idempotencyKey")) : null)
            : idempotencyKey.trim();
        try {
            Map<String, Object> result = transport.call(spokeKey, method, path, body, headers, effectiveIdempotency);
            Map<String, Object> out = new LinkedHashMap<>(result);
            out.put("simulated", false);
            out.put("source", "SPOKE_HTTP:" + spokeKey);
            out.put("spoke", spokeKey);
            out.put("action", action);
            out.put("tenantId", scope.getTenantId());
            out.put("maisonId", scope.getMaisonId());
            if (effectiveIdempotency != null && !effectiveIdempotency.isBlank()) {
                out.put("idempotencyKey", effectiveIdempotency);
            }
            recordOperation(scope, spokeKey, action, "COMPLETED", true, null, oms);
            return out;
        } catch (DcException e) {
            recordOperation(scope, spokeKey, action, "FAILED", false, e.getMessage(), oms);
            throw e;
        }
    }

    private void applyScope(Map<String, Object> payload) {
        TransactionScope scope = TransactionScopeContext.require();
        payload.putIfAbsent("tenantId", scope.getTenantId());
        if (scope.getMaisonId() != null) payload.putIfAbsent("maisonId", scope.getMaisonId());
        if (scope.getMarketId() != null) payload.putIfAbsent("marketId", scope.getMarketId());
        if (scope.getSellingEntityId() != null) payload.putIfAbsent("sellingEntityId", scope.getSellingEntityId());
    }

    private void validateCustomization(Object customization) {
        if (!(customization instanceof Map<?, ?> map) || map.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "customization must be a non-empty object");
        }
        if (map.size() > 20) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "customization supports at most 20 attributes");
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String key = String.valueOf(entry.getKey());
            String value = entry.getValue() == null ? "" : String.valueOf(entry.getValue());
            if (key.isBlank() || key.length() > 64 || value.length() > 256) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "customization attribute key/value exceeds allowed length");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void recordOperation(TransactionScope scope, String spokeKey, String action,
                                 String status, boolean success, String message, boolean oms) {
        if (businessSloMetrics != null) {
            businessSloMetrics.event("spoke_" + spokeKey + "_" + action, success ? "success" : "failure");
        }
        try {
            if (auditBridge != null) {
                auditBridge.record(scope.getTenantId(), IntegrationRequestContext.getWorkspaceId(),
                    IntegrationRequestContext.getActor(), "SPOKE_" + action.toUpperCase(Locale.ROOT),
                    "SPOKE:" + spokeKey, spokeKey, success ? "SUCCESS" : "FAIL",
                    TraceContext.getTraceId().orElse(null), null, message);
            }
        } catch (Exception e) {
            log.debug("Spoke audit bridge failed: {}", e.getMessage());
        }
        if (operationEventRepository == null) return;
        try {
            ConnectorOperationEvent event = new ConnectorOperationEvent();
            event.setTenantId(scope.getTenantId());
            event.setMaisonId(scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId());
            event.setConnectorId(connectorIdFor(scope, spokeKey, oms));
            event.setConnectorType(spokeKey);
            event.setAction(action);
            event.setStatus(status);
            event.setSuccess(success);
            event.setMessage(message == null ? null : message.length() > 512 ? message.substring(0, 512) : message);
            event.setActor(IntegrationRequestContext.getActor());
            event.setTraceId(TraceContext.getTraceId().orElse(null));
            event.setOperatedAt(LocalDateTime.now());
            operationEventRepository.save(event);
        } catch (Exception e) {
            log.debug("Spoke operation event persistence failed: {}", e.getMessage());
        }
    }

    private String connectorIdFor(TransactionScope scope, String spokeKey, boolean oms) {
        if (oms && bindingRepository != null) {
            String maison = scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId();
            return bindingRepository.findByTenantIdAndMaisonIdAndConnectorType(
                    scope.getTenantId(), maison, "oms")
                .map(MaisonConnectorBinding::getConnectorId)
                .orElse("oms-unbound");
        }
        return spokeKey + "-spoke";
    }

    private static String customizationHash(Map<?, ?> customization) {
        StringBuilder sb = new StringBuilder();
        customization.entrySet().stream()
            .sorted(java.util.Comparator.comparing(e -> String.valueOf(e.getKey())))
            .forEach(e -> sb.append(e.getKey()).append('=').append(e.getValue()).append(';'));
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static void requireInventoryFields(Map<String, Object> body) {
        if (body == null || body.get("sku") == null || String.valueOf(body.get("sku")).isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "sku is required");
        }
        Object qty = body.get("quantity");
        if (!(qty instanceof Number n) || n.intValue() <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "quantity must be a positive number");
        }
    }

    private static void requireOrderNo(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null || String.valueOf(body.get(key)).isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, key + " is required");
        }
    }

    private static void requireNonEmptyList(Map<String, Object> body, String key) {
        if (body == null || !(body.get(key) instanceof List<?> list) || list.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, key + " must be a non-empty array");
        }
    }

    private static String requirePath(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, name + " is required");
        }
        return value.trim();
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
    }
}
