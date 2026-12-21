package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.trace.TraceContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * P0-24 standard OMS sellable query and projection. Baison and Baozun raw response shapes are
 * mapped to one standard meaning; missing fields/mismatched SKU never become success. Projections
 * are keyed by tenant/maison/market/selling entity/node/channel/SKU and carry source, observed
 * time, version and expiry. Only confirmed AVAILABLE results are cached; explicit rejects and
 * unknown/failed outcomes invalidate any stale available projection and are never cached as success.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OmsSellableProjectionService {

    private final InventorySellableProjectionRepository projectionRepository;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    @Value("${ce.integration.simulator.allowed:false}")
    private boolean simulatorAllowed;

    @Value("${ce.integration.oms.timeout-ms:1500}")
    private long timeoutMs;

    @Value("${ce.integration.oms.projection-ttl-seconds:300}")
    private long projectionTtlSeconds;

    public record MappedResult(String status, boolean available, int quantity, String nodeCode,
                               String version, String message, String mappedFrom,
                               boolean explicitReject, boolean cacheableSuccess) {}

    public Map<String, Object> query(TransactionScope scope, Connector connector, ConnectorInstance instance,
                                     Map<String, Object> request) {
        if (scope == null || scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required for sellable query");
        }
        if (isGroupScope(scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot query commercial sellable inventory; switch to a Maison workspace");
        }
        String sku = request == null || request.get("sku") == null ? null : String.valueOf(request.get("sku")).trim();
        if (sku == null || sku.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "sku is required");
        }
        String requestedSellingEntity = text(request.get("sellingEntityId"));
        if (scope.getSellingEntityId() != null && !scope.getSellingEntityId().isBlank()
            && requestedSellingEntity != null && !scope.getSellingEntityId().equals(requestedSellingEntity)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Selling entity does not match the authenticated ownership scope");
        }
        String sellingEntityId = firstNonBlank(scope.getSellingEntityId(), requestedSellingEntity, "DEFAULT");
        String nodeCode = firstNonBlank(text(request.get("nodeCode")), "DEFAULT");
        String channel = firstNonBlank(text(request.get("channel")), "web").toLowerCase(Locale.ROOT);
        String marketId = firstNonBlank(scope.getMarketId(), "cn");
        String maisonId = firstNonBlank(scope.getMaisonId(), scope.getTenantId());
        String simulate = text(request.get("simulateResult"));
        if (simulate != null && !simulate.isBlank() && !simulatorAllowed) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Simulator is disabled in this environment");
        }
        String mode = simulate == null || simulate.isBlank() ? "available" : simulate.trim().toLowerCase(Locale.ROOT);
        LocalDateTime observedAt = LocalDateTime.now();
        LocalDateTime expiresAt = observedAt.plusSeconds(Math.max(projectionTtlSeconds, 1));

        // Determine the actual execution path up front. Only a real HTTP(S) endpoint without
        // simulator flags or simulator override takes the live path; everything else is synthetic
        // and must be labeled simulated=true + OMS_SIMULATOR.
        boolean explicitSimulation = simulate != null && !simulate.isBlank();
        String endpoint = instance == null ? null : instance.getEndpoint();
        boolean httpEndpoint = endpoint != null
            && (endpoint.startsWith("http://") || endpoint.startsWith("https://"));
        boolean flaggedSimulated = Boolean.TRUE.equals(connector.getSimulated())
            || (instance != null && Boolean.TRUE.equals(instance.getSimulated()));
        boolean syntheticPath = explicitSimulation || flaggedSimulated || !httpEndpoint;
        if (syntheticPath && !simulatorAllowed) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Simulator is disabled in this environment");
        }

        MappedResult mapped;
        switch (mode) {
            case "timeout" -> mapped = new MappedResult("TIMEOUT", false, 0, nodeCode, "n/a",
                "OMS dependency timed out; outcome unknown", "NONE", false, false);
            case "unavailable" -> mapped = new MappedResult("UNAVAILABLE", false, 0, nodeCode, "n/a",
                "OMS is unavailable", "NONE", false, false);
            case "auth_error", "authentication_error" -> mapped = new MappedResult("AUTH_ERROR", false, 0,
                nodeCode, "n/a", "OMS authentication/authorization failed", "NONE", false, false);
            case "config_error", "configuration_error" -> mapped = new MappedResult("CONFIG_ERROR", false, 0,
                nodeCode, "n/a", "OMS connector configuration is invalid", "NONE", false, false);
            case "unknown" -> mapped = new MappedResult("UNKNOWN", false, 0, nodeCode, "n/a",
                "OMS response could not be determined", "NONE", false, false);
            case "missing_field", "missing_fields" -> mapped = new MappedResult("CONFIG_ERROR", false, 0,
                nodeCode, "n/a", "OMS response is missing required fields", connectorMapping(connector), false, false);
            case "rejected" -> mapped = new MappedResult("OUT_OF_STOCK", false, 0, nodeCode,
                firstNonBlank(connector.getVersion(), "n/a"), "OMS explicitly rejected sellable request",
                connectorMapping(connector), true, false);
            default -> {
                int requestedQty = request.get("quantity") instanceof Number n ? Math.max(n.intValue(), 0) : 10;
                boolean forceOutOfStock = List.of("out_of_stock", "stockout").contains(mode);
                if (syntheticPath) {
                    mapped = mapProviderRaw(connector.getId(), sku,
                        syntheticRaw(connector.getId(), sku, nodeCode, connector.getVersion(), requestedQty,
                            forceOutOfStock, mode));
                } else {
                    mapped = queryLive(connector, instance, sku, nodeCode, requestedQty, forceOutOfStock);
                }
            }
        }

        boolean simulated = syntheticPath;
        String source = (simulated ? "OMS_SIMULATOR:" : "OMS_HTTP:") + connector.getId();
        boolean cacheable = mapped.cacheableSuccess() && mapped.available()
            && "AVAILABLE".equals(mapped.status());
        Long projectionId = inTransaction(() -> {
            InventorySellableProjection entity = projectionRepository
                .findByTenantIdAndMaisonIdAndMarketIdAndSellingEntityIdAndNodeCodeAndChannelAndSku(
                    scope.getTenantId(), maisonId, marketId, sellingEntityId, nodeCode, channel, sku)
                .orElse(null);
            if (cacheable) {
                if (entity == null) {
                    entity = new InventorySellableProjection();
                }
                entity.setTenantId(scope.getTenantId());
                entity.setMaisonId(maisonId);
                entity.setMarketId(marketId);
                entity.setSellingEntityId(sellingEntityId);
                entity.setConnectorId(connector.getId());
                entity.setNodeCode(nodeCode);
                entity.setChannel(channel);
                entity.setSku(sku);
                entity.setStatus(mapped.status());
                entity.setAvailable(mapped.available());
                entity.setQuantity(mapped.quantity());
                entity.setSource(source);
                entity.setVersion(mapped.version() == null ? "unknown" : mapped.version());
                entity.setObservedAt(observedAt);
                entity.setExpiresAt(expiresAt);
                entity.setSimulated(simulated);
                entity.setMessage(mapped.message());
                InventorySellableProjection saved = projectionRepository.save(entity);
                if (saved != null) {
                    entity = saved;
                }
                return entity.getId();
            }
            if (entity != null) {
                // Do not keep a stale AVAILABLE projection when the latest OMS result is a
                // reject/timeout/auth/config error/unknown outcome.
                projectionRepository.delete(entity);
            }
            return null;
        });

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tenantId", scope.getTenantId());
        result.put("maisonId", maisonId);
        result.put("marketId", marketId);
        result.put("sellingEntityId", sellingEntityId);
        result.put("nodeCode", nodeCode);
        result.put("channel", channel);
        result.put("sku", sku);
        result.put("connectorId", connector.getId());
        result.put("connectorName", connector.getName());
        result.put("version", mapped.version() == null ? connector.getVersion() : mapped.version());
        result.put("instanceId", instance == null ? null : instance.getId());
        result.put("simulated", simulated);
        result.put("status", mapped.status());
        result.put("available", mapped.available());
        result.put("quantity", mapped.available() ? mapped.quantity() : 0);
        result.put("retryable", List.of("TIMEOUT", "UNAVAILABLE", "UNKNOWN").contains(mapped.status()));
        result.put("explicitReject", mapped.explicitReject());
        result.put("cacheable", cacheable);
        result.put("inventoryPromise", false);
        result.put("allocationImplemented", false);
        result.put("message", mapped.message());
        result.put("observedAt", observedAt.toString());
        result.put("expiresAt", expiresAt.toString());
        result.put("source", source);
        result.put("mappedFrom", mapped.mappedFrom());
        result.put("projectionId", projectionId);
        return result;
    }

    private <T> T inTransaction(java.util.function.Supplier<T> action) {
        if (transactionManager == null) {
            return action.get();
        }
        return new TransactionTemplate(transactionManager).execute(status -> action.get());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> cached(TransactionScope scope, String sku, String channel, String nodeCode,
                                      String sellingEntityId) {
        if (scope == null || scope.getTenantId() == null) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if (isGroupScope(scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot read sellable inventory; switch to a Maison workspace");
        }
        String effectiveSellingEntity = firstNonBlank(scope.getSellingEntityId(), sellingEntityId, "DEFAULT");
        if (scope.getSellingEntityId() != null && sellingEntityId != null
            && !scope.getSellingEntityId().equals(sellingEntityId)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Selling entity does not match the ownership scope");
        }
        String maisonId = firstNonBlank(scope.getMaisonId(), scope.getTenantId());
        String marketId = firstNonBlank(scope.getMarketId(), "cn");
        String node = firstNonBlank(nodeCode, "DEFAULT");
        String ch = firstNonBlank(channel, "web").toLowerCase(Locale.ROOT);
        InventorySellableProjection projection = projectionRepository
            .findByTenantIdAndMaisonIdAndMarketIdAndSellingEntityIdAndNodeCodeAndChannelAndSku(
                scope.getTenantId(), maisonId, marketId, effectiveSellingEntity, node, ch, sku)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "No sellable projection for SKU: " + sku));
        if (projection.getExpiresAt() != null && LocalDateTime.now().isAfter(projection.getExpiresAt())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Sellable projection expired; query OMS again");
        }
        if (!Boolean.TRUE.equals(projection.getAvailable())
                || !"AVAILABLE".equalsIgnoreCase(projection.getStatus())) {
            throw new DcException(DcErrorCode.NOT_FOUND,
                "Latest OMS result is not available and is not cached as success");
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("projectionId", projection.getId());
        view.put("tenantId", projection.getTenantId());
        view.put("maisonId", projection.getMaisonId());
        view.put("marketId", projection.getMarketId());
        view.put("sellingEntityId", projection.getSellingEntityId());
        view.put("connectorId", projection.getConnectorId());
        view.put("nodeCode", projection.getNodeCode());
        view.put("channel", projection.getChannel());
        view.put("sku", projection.getSku());
        view.put("status", projection.getStatus());
        view.put("available", projection.getAvailable());
        view.put("quantity", projection.getQuantity());
        view.put("source", projection.getSource());
        view.put("mappedFrom", connectorMapping(projection.getConnectorId()));
        view.put("version", projection.getVersion());
        view.put("observedAt", projection.getObservedAt());
        view.put("expiresAt", projection.getExpiresAt());
        view.put("simulated", projection.getSimulated());
        view.put("message", projection.getMessage());
        view.put("retryable", false);
        view.put("explicitReject", false);
        view.put("cacheable", true);
        view.put("inventoryPromise", false);
        view.put("allocationImplemented", false);
        return view;
    }

    private MappedResult queryLive(Connector connector, ConnectorInstance instance, String sku,
                                   String nodeCode, int quantity, boolean forceOutOfStock) {
        try {
            String base = instance.getEndpoint().replaceAll("/+$", "");
            String path = connector.getId() != null && connector.getId().contains("baozun")
                ? "/api/inventory/query?itemCode=" + sku + "&nodeCode=" + nodeCode
                : "/api/inventory/stock?skuCode=" + sku + "&warehouseCode=" + nodeCode;
            HttpRequest request = HttpRequest.newBuilder(URI.create(base + path))
                .timeout(Duration.ofMillis(Math.max(timeoutMs, 100)))
                .header("Accept", "application/json")
                .header(TraceContext.TRACEPARENT_HEADER, TraceContext.traceparent())
                .header(TraceContext.TRACE_ID_HEADER, TraceContext.traceIdHeader())
                .GET().build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 401 || response.statusCode() == 403) {
                return new MappedResult("AUTH_ERROR", false, 0, nodeCode, "n/a",
                    "OMS authentication/authorization failed", connectorMapping(connector), false, false);
            }
            if (response.statusCode() == 400 || response.statusCode() == 404 || response.statusCode() == 422) {
                return new MappedResult("CONFIG_ERROR", false, 0, nodeCode, "n/a",
                    "OMS request/configuration error (HTTP " + response.statusCode() + ")", connectorMapping(connector), false, false);
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return new MappedResult("UNAVAILABLE", false, 0, nodeCode, "n/a",
                    "OMS unavailable (HTTP " + response.statusCode() + ")", connectorMapping(connector), false, false);
            }
            JsonNode raw = objectMapper.readTree(response.body());
            return mapProviderRaw(connector.getId(), sku, raw);
        } catch (java.net.http.HttpTimeoutException e) {
            return new MappedResult("TIMEOUT", false, 0, nodeCode, "n/a",
                "OMS dependency timed out; outcome unknown", connectorMapping(connector), false, false);
        } catch (Exception e) {
            return new MappedResult("UNAVAILABLE", false, 0, nodeCode, "n/a",
                "OMS connection failed: " + e.getClass().getSimpleName(), connectorMapping(connector), false, false);
        }
    }

    private JsonNode syntheticRaw(String connectorId, String sku, String nodeCode, String version,
                                  int quantity, boolean forceOutOfStock, String mode) {
        Map<String, Object> raw = new LinkedHashMap<>();
        boolean baozun = connectorId != null && connectorId.contains("baozun");
        if (baozun) {
            if ("rejected".equals(mode)) {
                raw.put("success", false);
                raw.put("errorCode", "ITEM_NOT_SELLABLE");
                raw.put("message", "Item rejected by OMS-Baozun");
            } else {
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("itemCode", sku);
                result.put("availableQuantity", forceOutOfStock ? 0 : quantity);
                result.put("nodeCode", nodeCode);
                result.put("dataVersion", version == null ? "v1" : version);
                raw.put("success", true);
                raw.put("result", result);
            }
        } else {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("skuCode", sku);
            data.put("stockQty", forceOutOfStock ? 0 : quantity);
            data.put("warehouseCode", nodeCode);
            data.put("stockVersion", version == null ? "v1" : version);
            raw.put("code", "0");
            raw.put("data", data);
        }
        return objectMapper.valueToTree(raw);
    }

    MappedResult mapProviderRaw(String connectorId, String expectedSku, JsonNode raw) {
        if (raw == null || raw.isMissingNode() || raw.isNull()) {
            return new MappedResult("CONFIG_ERROR", false, 0, "n/a", "n/a",
                "OMS response is empty", connectorMapping(connectorId), false, false);
        }
        boolean baozun = connectorId != null && connectorId.contains("baozun");
        if (baozun) {
            if (raw.has("success") && raw.path("success").isBoolean() && !raw.path("success").asBoolean()) {
                String errorCode = raw.path("errorCode").asText("");
                if ("ITEM_NOT_SELLABLE".equalsIgnoreCase(errorCode)) {
                    return new MappedResult("OUT_OF_STOCK", false, 0, "DEFAULT", "n/a",
                        "OMS explicitly rejected item as not sellable", "BAOZUN_V1", true, false);
                }
                return new MappedResult("CONFIG_ERROR", false, 0, "DEFAULT", "n/a",
                    "OMS-Baozun returned failure: " + errorCode, "BAOZUN_V1", false, false);
            }
            JsonNode result = raw.path("result");
            if (!result.isObject()) {
                return new MappedResult("CONFIG_ERROR", false, 0, "DEFAULT", "n/a",
                    "OMS-Baozun result node missing", "BAOZUN_V1", false, false);
            }
            String sku = result.path("itemCode").asText(null);
            JsonNode qtyNode = result.path("availableQuantity");
            String version = result.path("dataVersion").asText(null);
            String node = result.path("nodeCode").asText("DEFAULT");
            if (sku == null || !sku.equals(expectedSku) || !qtyNode.isNumber() || version == null || version.isBlank()) {
                return new MappedResult("CONFIG_ERROR", false, 0, node, version == null ? "n/a" : version,
                    "OMS-Baozun response missing required fields or SKU mismatch", "BAOZUN_V1", false, false);
            }
            int qty = Math.max(qtyNode.intValue(), 0);
            if (qty <= 0) {
                return new MappedResult("OUT_OF_STOCK", false, 0, node, version,
                    "Confirmed out of stock from OMS-Baozun", "BAOZUN_V1", true, false);
            }
            return new MappedResult("AVAILABLE", true, qty, node, version,
                "Availability returned by OMS-Baozun (no exclusive allocation promise)", "BAOZUN_V1", false, true);
        }
        String code = raw.path("code").asText("");
        JsonNode data = raw.path("data");
        if (!"0".equals(code) || !data.isObject()) {
            if ("REJECT".equalsIgnoreCase(code) || "ITEM_NOT_SELLABLE".equalsIgnoreCase(raw.path("message").asText(""))) {
                return new MappedResult("OUT_OF_STOCK", false, 0, "DEFAULT", "n/a",
                    "OMS explicitly rejected item as not sellable", "BAISON_V1", true, false);
            }
            return new MappedResult("CONFIG_ERROR", false, 0, "DEFAULT", "n/a",
                "OMS-Baison response code/data invalid", "BAISON_V1", false, false);
        }
        String sku = data.path("skuCode").asText(null);
        JsonNode qtyNode = data.path("stockQty");
        String version = data.path("stockVersion").asText(null);
        String node = data.path("warehouseCode").asText("DEFAULT");
        if (sku == null || !sku.equals(expectedSku) || !qtyNode.isNumber() || version == null || version.isBlank()) {
            return new MappedResult("CONFIG_ERROR", false, 0, node, version == null ? "n/a" : version,
                "OMS-Baison response missing required fields or SKU mismatch", "BAISON_V1", false, false);
        }
        int qty = Math.max(qtyNode.intValue(), 0);
        if (qty <= 0) {
            return new MappedResult("OUT_OF_STOCK", false, 0, node, version,
                "Confirmed out of stock from OMS-Baison", "BAISON_V1", true, false);
        }
        return new MappedResult("AVAILABLE", true, qty, node, version,
            "Availability returned by OMS-Baison (no exclusive allocation promise)", "BAISON_V1", false, true);
    }

    private static boolean isGroupScope(TransactionScope scope) {
        if (scope == null) return false;
        return "group".equalsIgnoreCase(scope.getTenantId())
            || "group".equalsIgnoreCase(scope.getMaisonId());
    }

    private String connectorMapping(Connector connector) {
        return connectorMapping(connector == null ? null : connector.getId());
    }

    private String connectorMapping(String connectorId) {
        return connectorId != null && connectorId.contains("baozun") ? "BAOZUN_V1" : "BAISON_V1";
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }
}
