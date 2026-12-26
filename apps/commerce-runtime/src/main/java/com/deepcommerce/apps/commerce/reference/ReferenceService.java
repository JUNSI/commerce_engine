package com.deepcommerce.apps.commerce.reference;

import com.deepcommerce.common.web.client.InternalHttpClient;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves the scoped, read-only sales reference context for the Sales Workspace.
 *
 * <p>Primary source: Integration Runtime external master-data projection
 * (SAP product/store, CRM customer, OMS/PSP merchant references). The context payload is
 * intentionally bounded; dropdown option lookups must use the paged {@code options}
 * search so large external master-data sets are never loaded into the browser. When
 * {@code ce.synthetic.enabled=true} only (local/dev), an explicitly-marked synthetic
 * reference seed may be used as a fallback; production never fabricates master data.</p>
 */
@Slf4j
@Service
public class ReferenceService {

    private final ObjectMapper objectMapper;
    private final String integrationUrl;
    private final String managementUrl;
    private final boolean syntheticEnabled;

    public ReferenceService(
            ObjectMapper objectMapper,
            @Value("${ce.integration.url:http://integration-runtime:8080}") String integrationUrl,
            @Value("${ce.management.url:}") String managementUrl,
            @Value("${ce.synthetic.enabled:false}") boolean syntheticEnabled) {
        this.objectMapper = objectMapper;
        this.integrationUrl = integrationUrl;
        this.managementUrl = managementUrl;
        this.syntheticEnabled = syntheticEnabled;
    }

    public Map<String, Object> salesContext(String authorization, TransactionScope scope) {
        requireScope(scope);
        Map<String, String> headers = scopeHeaders(authorization, scope);

        Map<String, Object> projected = null;
        String integrationError = null;
        if (integrationUrl != null && !integrationUrl.isBlank()) {
            try {
                String url = trimSlash(integrationUrl) + "/api/v1/integrations/master-data/sales-context";
                InternalHttpClient.Response response = InternalHttpClient.get(url, headers, Duration.ofSeconds(3));
                if (response.status() == 401 || response.status() == 403) {
                    throw new DcException(DcErrorCode.FORBIDDEN,
                        "Sales reference projection is not authorized for the current scope");
                }
                if (response.status() >= 200 && response.status() < 300) {
                    Map<String, Object> data = unwrap(objectMapper.readTree(response.body()));
                    if (hasUsableReference(data)) {
                        return data;
                    }
                    integrationError = "Integration Runtime master-data projection is empty or not fully synced";
                } else {
                    integrationError = "Integration Runtime master-data projection returned HTTP " + response.status();
                }
            } catch (DcException e) {
                throw e;
            } catch (InternalHttpClient.InternalHttpException e) {
                integrationError = "Integration Runtime master-data projection is unavailable: " + e.getMessage();
                log.warn("Sales reference projection lookup failed: {}", e.getMessage());
            } catch (Exception e) {
                integrationError = "Integration Runtime master-data projection response is invalid";
                log.warn("Sales reference projection response parse failed: {}", e.getMessage());
            }
        } else {
            integrationError = "Integration Runtime URL is not configured";
        }

        if (syntheticEnabled && managementUrl != null && !managementUrl.isBlank()) {
            try {
                String url = trimSlash(managementUrl) + "/api/v1/synthetic/reference-data";
                InternalHttpClient.Response response = InternalHttpClient.get(url, headers, Duration.ofSeconds(3));
                if (response.status() >= 200 && response.status() < 300) {
                    Map<String, Object> data = unwrap(objectMapper.readTree(response.body()));
                    if (hasUsableReference(data)) {
                        log.warn("Using synthetic sales reference data because ce.synthetic.enabled=true (local/dev only)");
                        return data;
                    }
                }
            } catch (Exception e) {
                log.warn("Synthetic reference fallback failed: {}", e.getMessage());
            }
        }
        throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
            "Sales reference data is unavailable: " + (integrationError == null
                ? "external master-data projection has not been synced" : integrationError));
    }

    /**
     * Server-filtered, paged reference option lookup for Sales Workspace pickers
     * (customers/products/stores). Never returns the full external projection.
     */
    public Map<String, Object> options(String domain, String q, String channel, int page, int size,
                                       String authorization, TransactionScope scope) {
        requireScope(scope);
        String domainSegment = normalizeOptionDomain(domain);
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 50);
        Map<String, String> headers = scopeHeaders(authorization, scope);
        String integrationError = null;

        if (integrationUrl != null && !integrationUrl.isBlank()) {
            try {
                StringBuilder url = new StringBuilder(trimSlash(integrationUrl))
                    .append("/api/v1/integrations/master-data/")
                    .append(domainSegment)
                    .append("?page=").append(safePage)
                    .append("&size=").append(safeSize);
                if (q != null && !q.isBlank()) {
                    url.append("&q=").append(URLEncoder.encode(q.trim(), StandardCharsets.UTF_8));
                }
                if (channel != null && !channel.isBlank()) {
                    url.append("&channel=").append(URLEncoder.encode(channel.trim(), StandardCharsets.UTF_8));
                }
                InternalHttpClient.Response response = InternalHttpClient.get(url.toString(), headers, Duration.ofSeconds(3));
                if (response.status() == 401 || response.status() == 403) {
                    throw new DcException(DcErrorCode.FORBIDDEN,
                        "Sales reference options are not authorized for the current scope");
                }
                if (response.status() >= 200 && response.status() < 300) {
                    Map<String, Object> data = unwrap(objectMapper.readTree(response.body()));
                    return toOptionsResult(data, domainSegment, safePage, safeSize);
                }
                integrationError = "Integration Runtime master-data projection returned HTTP " + response.status();
            } catch (DcException e) {
                throw e;
            } catch (InternalHttpClient.InternalHttpException e) {
                integrationError = "Integration Runtime master-data projection is unavailable: " + e.getMessage();
                log.warn("Reference option lookup failed for {}: {}", domainSegment, e.getMessage());
            } catch (Exception e) {
                integrationError = "Integration Runtime master-data projection response is invalid";
                log.warn("Reference option response parse failed for {}: {}", domainSegment, e.getMessage());
            }
        } else {
            integrationError = "Integration Runtime URL is not configured";
        }

        if (syntheticEnabled && managementUrl != null && !managementUrl.isBlank()) {
            try {
                String url = trimSlash(managementUrl) + "/api/v1/synthetic/reference-data";
                InternalHttpClient.Response response = InternalHttpClient.get(url, headers, Duration.ofSeconds(3));
                if (response.status() >= 200 && response.status() < 300) {
                    Map<String, Object> data = unwrap(objectMapper.readTree(response.body()));
                    return syntheticOptions(data, domainSegment, q, channel, safePage, safeSize, scope);
                }
            } catch (Exception e) {
                log.warn("Synthetic reference options fallback failed: {}", e.getMessage());
            }
        }
        throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
            "Sales reference options are unavailable: " + (integrationError == null
                ? "external master-data projection has not been synced" : integrationError));
    }

    private String normalizeOptionDomain(String domain) {
        String value = domain == null ? "" : domain.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "customer", "customers" -> "customers";
            case "product", "products" -> "products";
            case "store", "stores" -> "stores";
            default -> throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Unsupported reference option domain: " + domain);
        };
    }

    private Map<String, Object> toOptionsResult(Map<String, Object> data, String domain, int page, int size) {
        List<Map<String, Object>> items = new ArrayList<>();
        Object rawItems = data.get("items");
        if (rawItems instanceof List<?> rows) {
            for (Object row : rows) {
                if (row instanceof Map<?, ?> item) {
                    Object payload = item.get("payload");
                    if (payload instanceof Map<?, ?> payloadMap) {
                        Map<String, Object> clean = new LinkedHashMap<>();
                        payloadMap.forEach((k, v) -> clean.put(String.valueOf(k), v));
                        Object sourceSystem = item.get("sourceSystem");
                        if (sourceSystem != null) clean.put("_sourceSystem", sourceSystem);
                        Object syncStatus = item.get("syncStatus");
                        if (syncStatus != null) clean.put("_syncStatus", syncStatus);
                        items.add(clean);
                    }
                }
            }
        }
        long total = data.get("total") instanceof Number n ? n.longValue() : items.size();
        boolean hasNext = data.get("hasNext") instanceof Boolean b ? b : ((long) (page + 1) * size < total);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("domain", domain);
        result.put("items", items);
        result.put("total", total);
        result.put("page", page);
        result.put("size", size);
        result.put("hasNext", hasNext);
        result.put("source", data.getOrDefault("source", "INTEGRATION_PROJECTION"));
        if (data.get("sync") != null) result.put("sync", data.get("sync"));
        return result;
    }

    private Map<String, Object> syntheticOptions(Map<String, Object> data, String domain, String q, String channel,
                                                 int page, int size, TransactionScope scope) {
        List<Map<String, Object>> all = new ArrayList<>();
        List<Map<String, Object>> maisons = new ArrayList<>();
        if (data.get("maisons") instanceof List<?> rows) {
            for (Object row : rows) {
                if (row instanceof Map<?, ?> map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> maison = (Map<String, Object>) map;
                    maisons.add(maison);
                }
            }
        }
        Map<String, Object> maison = maisons.stream()
            .filter(m -> scope.getTenantId().equals(String.valueOf(m.get("tenantId")))
                || (scope.getMaisonId() != null && scope.getMaisonId().equals(String.valueOf(m.get("maisonId")))))
            .findFirst().orElse(maisons.isEmpty() ? Map.of() : maisons.get(0));
        Object source = switch (domain) {
            case "customers" -> maison.get("identities");
            case "stores" -> maison.get("stores");
            case "products" -> maison.get("products") != null ? maison.get("products") : data.get("products");
            default -> List.of();
        };
        if (source instanceof List<?> rows) {
            for (Object row : rows) {
                if (!(row instanceof Map<?, ?> map)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> item = (Map<String, Object>) map;
                if ("stores".equals(domain) && channel != null && !channel.isBlank()) {
                    String itemChannel = item.get("channel") == null ? "" : String.valueOf(item.get("channel"));
                    if (!itemChannel.equalsIgnoreCase(channel.trim())) continue;
                }
                if (q != null && !q.isBlank()) {
                    try {
                        String haystack = objectMapper.writeValueAsString(item).toLowerCase(Locale.ROOT);
                        if (!haystack.contains(q.trim().toLowerCase(Locale.ROOT))) continue;
                    } catch (Exception ignored) {
                        // keep item when serialization fails
                    }
                }
                all.add(item);
            }
        }
        int from = Math.min(page * size, all.size());
        int to = Math.min(from + size, all.size());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("domain", domain);
        result.put("items", new ArrayList<>(all.subList(from, to)));
        result.put("total", all.size());
        result.put("page", page);
        result.put("size", size);
        result.put("hasNext", to < all.size());
        result.put("source", "SYNTHETIC_SEED");
        return result;
    }

    private void requireScope(TransactionScope scope) {
        if (scope == null || scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId().trim())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot read Maison sales reference data");
        }
    }

    private Map<String, String> scopeHeaders(String authorization, TransactionScope scope) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (authorization != null && !authorization.isBlank()) {
            headers.put("Authorization", authorization);
        }
        headers.put("X-CE-Tenant-Id", scope.getTenantId());
        if (scope.getMaisonId() != null && !scope.getMaisonId().isBlank()) {
            headers.put("X-CE-Maison-Id", scope.getMaisonId());
        }
        if (scope.getMarketId() != null && !scope.getMarketId().isBlank()) {
            headers.put("X-CE-Market-Id", scope.getMarketId());
        }
        if (scope.getSellingEntityId() != null && !scope.getSellingEntityId().isBlank()) {
            headers.put("X-CE-Selling-Entity-Id", scope.getSellingEntityId());
        }
        headers.put("X-Request-Id", TraceContext.getOrCreate());
        return headers;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> unwrap(JsonNode root) {
        JsonNode data = root != null && root.has("data") ? root.get("data") : root;
        if (data == null || !data.isObject()) {
            return new LinkedHashMap<>();
        }
        return objectMapper.convertValue(data, LinkedHashMap.class);
    }

    private boolean hasUsableReference(Map<String, Object> data) {
        if (data == null || data.isEmpty()) return false;
        JsonNode node = objectMapper.valueToTree(data);
        JsonNode maisons = node.path("maisons");
        if (maisons.isArray() && !maisons.isEmpty()) {
            JsonNode first = maisons.get(0);
            boolean stores = first.path("stores").isArray() && !first.path("stores").isEmpty();
            boolean products = first.path("products").isArray() && !first.path("products").isEmpty();
            return stores && products;
        }
        JsonNode stores = node.path("stores");
        JsonNode products = node.path("products");
        return stores.isArray() && !stores.isEmpty() && products.isArray() && !products.isEmpty();
    }

    private static String trimSlash(String value) {
        return value.replaceAll("/+$", "");
    }
}
