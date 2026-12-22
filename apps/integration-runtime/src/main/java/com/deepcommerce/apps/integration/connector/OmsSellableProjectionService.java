package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.common.web.client.InternalHttpClient;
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
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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

    @Autowired(required = false)
    private ConnectorCredentialResolver credentialResolver;

    private static final Set<String> SIMULATE_MODES = Set.of(
        "available", "out_of_stock", "stockout", "rejected", "timeout", "unavailable",
        "auth_error", "authentication_error", "config_error", "configuration_error",
        "unknown", "missing_field", "missing_fields");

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
        if (request == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "request body is required");
        }
        String sku = request.get("sku") == null ? null : String.valueOf(request.get("sku")).trim();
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
        if (simulate != null && !simulate.isBlank()) {
            if (!simulatorAllowed) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Simulator is disabled in this environment");
            }
            if (!SIMULATE_MODES.contains(simulate.trim().toLowerCase(Locale.ROOT))) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Unsupported simulateResult: " + simulate + ". Allowed: " + SIMULATE_MODES);
            }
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

        OmsProviderProfile profile = OmsProviderProfile.resolve(connector, instance);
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
                nodeCode, "n/a", "OMS response is missing required fields", profile.mappingVersion(), false, false);
            case "rejected" -> mapped = new MappedResult("OUT_OF_STOCK", false, 0, nodeCode,
                firstNonBlank(connector.getVersion(), "n/a"), "OMS explicitly rejected sellable request",
                profile.mappingVersion(), true, false);
            default -> {
                int requestedQty = request.get("quantity") instanceof Number n ? Math.max(n.intValue(), 0) : 10;
                boolean forceOutOfStock = List.of("out_of_stock", "stockout").contains(mode);
                if (syntheticPath) {
                    mapped = mapProviderRaw(profile, sku,
                        syntheticRaw(profile, sku, nodeCode, connector.getVersion(), requestedQty,
                            forceOutOfStock, mode));
                } else {
                    mapped = queryLive(connector, instance, profile, sku, nodeCode, requestedQty, forceOutOfStock);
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
        result.put("operationStatus", operationStatusFor(mapped.status()));
        result.put("operationSucceeded", operationSucceededFor(mapped.status()));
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
        view.put("operationStatus", operationStatusFor(projection.getStatus()));
        view.put("operationSucceeded", operationSucceededFor(projection.getStatus()));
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

    private MappedResult queryLive(Connector connector, ConnectorInstance instance, OmsProviderProfile profile,
                                   String sku, String nodeCode, int quantity, boolean forceOutOfStock) {
        try {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Accept", "application/json");
            if (credentialResolver != null) {
                ConnectorCredentialResolver.ResolvedAuth auth = credentialResolver.resolve(instance);
                if (!auth.ok()) {
                    return new MappedResult(auth.errorCode(), false, 0, nodeCode, "n/a",
                        auth.errorMessage(), profile.mappingVersion(), false, false);
                }
                headers.putAll(auth.headers());
            }
            String base = instance.getEndpoint().replaceAll("/+$", "");
            String encodedSku = URLEncoder.encode(sku, StandardCharsets.UTF_8);
            String encodedNode = URLEncoder.encode(nodeCode == null ? "DEFAULT" : nodeCode, StandardCharsets.UTF_8);
            String path;
            if (profile.baozunShape()) {
                path = "/api/inventory/query?itemCode=" + encodedSku + "&nodeCode=" + encodedNode;
            } else {
                path = "/api/inventory/stock?skuCode=" + encodedSku + "&warehouseCode=" + encodedNode;
            }
            long effectiveTimeout = timeoutMs;
            if (instance.getTimeoutMs() != null && instance.getTimeoutMs() > 0) {
                effectiveTimeout = Math.min(effectiveTimeout, instance.getTimeoutMs());
            }
            InternalHttpClient.Response response = InternalHttpClient.get(
                base + path, headers, Duration.ofMillis(Math.max(effectiveTimeout, 100)));
            if (response.status() == 401 || response.status() == 403) {
                return new MappedResult("AUTH_ERROR", false, 0, nodeCode, "n/a",
                    "OMS authentication/authorization failed", profile.mappingVersion(), false, false);
            }
            if (response.status() == 400 || response.status() == 404 || response.status() == 422) {
                return new MappedResult("CONFIG_ERROR", false, 0, nodeCode, "n/a",
                    "OMS request/configuration error (HTTP " + response.status() + ")", profile.mappingVersion(), false, false);
            }
            if (response.status() < 200 || response.status() >= 300) {
                return new MappedResult("UNAVAILABLE", false, 0, nodeCode, "n/a",
                    "OMS unavailable (HTTP " + response.status() + ")", profile.mappingVersion(), false, false);
            }
            JsonNode raw = objectMapper.readTree(response.body());
            return mapProviderRaw(profile, sku, raw);
        } catch (InternalHttpClient.InternalHttpException e) {
            if (e.isTimeout()) {
                return new MappedResult("TIMEOUT", false, 0, nodeCode, "n/a",
                    "OMS dependency timed out; outcome unknown", profile.mappingVersion(), false, false);
            }
            return new MappedResult("UNAVAILABLE", false, 0, nodeCode, "n/a",
                "OMS connection failed: " + e.getMessage(), profile.mappingVersion(), false, false);
        } catch (Exception e) {
            return new MappedResult("UNAVAILABLE", false, 0, nodeCode, "n/a",
                "OMS connection failed: " + e.getClass().getSimpleName(), profile.mappingVersion(), false, false);
        }
    }

    private static String operationStatusFor(String status) {
        return "AVAILABLE".equalsIgnoreCase(status) || "OUT_OF_STOCK".equalsIgnoreCase(status)
            ? "COMPLETED" : "FAILED";
    }

    private static boolean operationSucceededFor(String status) {
        return "COMPLETED".equals(operationStatusFor(status));
    }

    private JsonNode syntheticRaw(OmsProviderProfile profile, String sku, String nodeCode, String version,
                                  int quantity, boolean forceOutOfStock, String mode) {
        Map<String, Object> raw = new LinkedHashMap<>();
        boolean baozun = profile != null && profile.baozunShape();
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
        return mapProviderRaw(OmsProviderProfile.resolveById(connectorId), expectedSku, raw);
    }

    MappedResult mapProviderRaw(OmsProviderProfile profile, String expectedSku, JsonNode raw) {
        String mappingVersion = profile == null ? OmsProviderProfile.BAISON.mappingVersion() : profile.mappingVersion();
        if (raw == null || raw.isMissingNode() || raw.isNull()) {
            return new MappedResult("CONFIG_ERROR", false, 0, "n/a", "n/a",
                "OMS response is empty", mappingVersion, false, false);
        }
        boolean baozun = profile != null && profile.baozunShape();
        if (baozun) {
            if (raw.has("success") && raw.path("success").isBoolean() && !raw.path("success").asBoolean()) {
                String errorCode = raw.path("errorCode").asText("");
                if ("ITEM_NOT_SELLABLE".equalsIgnoreCase(errorCode)) {
                    return new MappedResult("OUT_OF_STOCK", false, 0, "DEFAULT", "n/a",
                        "OMS explicitly rejected item as not sellable", mappingVersion, true, false);
                }
                return new MappedResult("CONFIG_ERROR", false, 0, "DEFAULT", "n/a",
                    "OMS-Baozun returned failure: " + errorCode, mappingVersion, false, false);
            }
            JsonNode result = raw.path("result");
            if (!result.isObject()) {
                return new MappedResult("CONFIG_ERROR", false, 0, "DEFAULT", "n/a",
                    "OMS-Baozun result node missing", mappingVersion, false, false);
            }
            String sku = result.path("itemCode").asText(null);
            JsonNode qtyNode = result.path("availableQuantity");
            String version = result.path("dataVersion").asText(null);
            String node = result.path("nodeCode").asText("DEFAULT");
            if (sku == null || !sku.equals(expectedSku) || !qtyNode.isNumber() || version == null || version.isBlank()) {
                return new MappedResult("CONFIG_ERROR", false, 0, node, version == null ? "n/a" : version,
                    "OMS-Baozun response missing required fields or SKU mismatch", mappingVersion, false, false);
            }
            int qty = Math.max(qtyNode.intValue(), 0);
            if (qty <= 0) {
                return new MappedResult("OUT_OF_STOCK", false, 0, node, version,
                    "Confirmed out of stock from OMS-Baozun", mappingVersion, true, false);
            }
            return new MappedResult("AVAILABLE", true, qty, node, version,
                "Availability returned by OMS-Baozun (no exclusive allocation promise)", mappingVersion, false, true);
        }
        String code = raw.path("code").asText("");
        JsonNode data = raw.path("data");
        if (!"0".equals(code) || !data.isObject()) {
            if ("REJECT".equalsIgnoreCase(code) || "ITEM_NOT_SELLABLE".equalsIgnoreCase(raw.path("message").asText(""))) {
                return new MappedResult("OUT_OF_STOCK", false, 0, "DEFAULT", "n/a",
                    "OMS explicitly rejected item as not sellable", mappingVersion, true, false);
            }
            return new MappedResult("CONFIG_ERROR", false, 0, "DEFAULT", "n/a",
                "OMS-Baison response code/data invalid", mappingVersion, false, false);
        }
        String sku = data.path("skuCode").asText(null);
        JsonNode qtyNode = data.path("stockQty");
        String version = data.path("stockVersion").asText(null);
        String node = data.path("warehouseCode").asText("DEFAULT");
        if (sku == null || !sku.equals(expectedSku) || !qtyNode.isNumber() || version == null || version.isBlank()) {
            return new MappedResult("CONFIG_ERROR", false, 0, node, version == null ? "n/a" : version,
                "OMS-Baison response missing required fields or SKU mismatch", mappingVersion, false, false);
        }
        int qty = Math.max(qtyNode.intValue(), 0);
        if (qty <= 0) {
            return new MappedResult("OUT_OF_STOCK", false, 0, node, version,
                "Confirmed out of stock from OMS-Baison", mappingVersion, true, false);
        }
        return new MappedResult("AVAILABLE", true, qty, node, version,
            "Availability returned by OMS-Baison (no exclusive allocation promise)", mappingVersion, false, true);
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
        return OmsProviderProfile.resolveById(connectorId).mappingVersion();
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
