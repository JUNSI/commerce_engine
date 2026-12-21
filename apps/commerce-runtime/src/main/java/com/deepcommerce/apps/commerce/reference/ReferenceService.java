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

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Resolves the scoped, read-only sales reference context for the Sales Workspace.
 *
 * <p>Primary source: Integration Runtime external master-data projection
 * (SAP product/store, CRM customer, OMS/PSP merchant references). When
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
        if (scope == null || scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId().trim())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot read Maison sales reference data");
        }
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
