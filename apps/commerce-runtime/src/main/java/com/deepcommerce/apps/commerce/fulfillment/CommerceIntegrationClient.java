package com.deepcommerce.apps.commerce.fulfillment;

import com.deepcommerce.common.web.client.InternalHttpClient;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Commerce Runtime -> Integration Runtime capability client. Uses short-lived service JWT
 * (audience integration-api, role integrator, scope order:write) and carries the current
 * transaction scope headers. Fails closed on missing URL/secret or non-2xx responses.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CommerceIntegrationClient {

    private final ObjectMapper objectMapper;
    private final Environment environment;

    @Value("${ce.integration.url:}")
    private String integrationUrl;

    @Value("${ce.internal.outbound.secret:${CE_IDENTITY_HMAC_SECRET:${CE_AUTH_HMAC_SECRET:}}}")
    private String hmacSecret;

    @Value("${ce.internal.outbound.issuer:${CE_AUTH_ISSUER:${KEYCLOAK_ISSUER:ce-local-dev}}}")
    private String issuer;

    @Value("${ce.internal.outbound.audience:integration-api}")
    private String audience;

    @Value("${ce.internal.outbound.roles:integrator}")
    private String roles;

    @Value("${ce.internal.outbound.scope:order:write}")
    private String scope;

    @Value("${ce.internal.callback.timeout-ms:3000}")
    private long timeoutMs;

    public Map<String, Object> omsHandoff(TransactionScope scope, Map<String, Object> body, String idempotencyKey) {
        return call("POST", "/api/v1/integrations/oms/handoff", body, idempotencyKey, scope);
    }

    public Map<String, Object> omsCancel(TransactionScope scope, String orderNo, Map<String, Object> body,
                                         String idempotencyKey) {
        return call("POST", "/api/v1/integrations/oms/orders/" + encode(orderNo) + "/cancel",
            body, idempotencyKey, scope);
    }

    public Map<String, Object> omsModify(TransactionScope scope, String orderNo, Map<String, Object> body,
                                         String idempotencyKey) {
        return call("POST", "/api/v1/integrations/oms/orders/" + encode(orderNo) + "/modify",
            body, idempotencyKey, scope);
    }

    public Map<String, Object> omsReturn(TransactionScope scope, String orderNo, Map<String, Object> body,
                                         String idempotencyKey) {
        return call("POST", "/api/v1/integrations/oms/orders/" + encode(orderNo) + "/return",
            body, idempotencyKey, scope);
    }

    public Map<String, Object> omsExchange(TransactionScope scope, String orderNo, Map<String, Object> body,
                                           String idempotencyKey) {
        return call("POST", "/api/v1/integrations/oms/orders/" + encode(orderNo) + "/exchange",
            body, idempotencyKey, scope);
    }

    public Map<String, Object> omsPreorder(TransactionScope scope, Map<String, Object> body,
                                           String idempotencyKey) {
        return call("POST", "/api/v1/integrations/oms/preorder", body, idempotencyKey, scope);
    }

    public Map<String, Object> omsPreorderCancel(TransactionScope scope, String preorderNo,
                                                 Map<String, Object> body, String idempotencyKey) {
        return call("POST", "/api/v1/integrations/oms/preorder/" + encode(preorderNo) + "/cancel",
            body, idempotencyKey, scope);
    }

    public Map<String, Object> omsInventorySync(TransactionScope scope, Map<String, Object> body,
                                                String idempotencyKey) {
        return call("POST", "/api/v1/integrations/oms/inventory/sync", body, idempotencyKey, scope);
    }

    public Map<String, Object> omsInventoryAvailability(TransactionScope scope, String sku, String nodeCode) {
        String path = "/api/v1/integrations/oms/inventory/availability?sku=" + encode(sku);
        if (nodeCode != null && !nodeCode.isBlank()) path += "&nodeCode=" + encode(nodeCode);
        return call("GET", path, null, null, scope);
    }

    public Map<String, Object> omsInventoryFeed(TransactionScope scope, String since) {
        String path = "/api/v1/integrations/oms/inventory/feed";
        if (since != null && !since.isBlank()) path += "?since=" + encode(since);
        return call("GET", path, null, null, scope);
    }

    public Map<String, Object> omsInventoryReserve(TransactionScope scope, Map<String, Object> body,
                                                   String idempotencyKey) {
        return call("POST", "/api/v1/integrations/oms/inventory/reserve", body, idempotencyKey, scope);
    }

    public Map<String, Object> omsInventoryRelease(TransactionScope scope, Map<String, Object> body,
                                                   String idempotencyKey) {
        return call("POST", "/api/v1/integrations/oms/inventory/release", body, idempotencyKey, scope);
    }

    public Map<String, Object> omsInventoryConvert(TransactionScope scope, Map<String, Object> body,
                                                   String idempotencyKey) {
        return call("POST", "/api/v1/integrations/oms/inventory/convert", body, idempotencyKey, scope);
    }

    public Map<String, Object> omsInventoryRestock(TransactionScope scope, Map<String, Object> body,
                                                   String idempotencyKey) {
        return call("POST", "/api/v1/integrations/oms/inventory/restock", body, idempotencyKey, scope);
    }

    public Map<String, Object> omsInventoryReservationStatus(TransactionScope scope, String reservationNo) {
        return call("GET", "/api/v1/integrations/oms/inventory/reservations/" + encode(reservationNo),
            null, null, scope);
    }

    public Map<String, Object> carrierPickup(TransactionScope scope, Map<String, Object> body,
                                             String idempotencyKey) {
        return call("POST", "/api/v1/integrations/carrier/pickups", body, idempotencyKey, scope);
    }

    public Map<String, Object> carrierTracking(TransactionScope scope, String trackingNo) {
        return call("GET", "/api/v1/integrations/carrier/tracking/" + encode(trackingNo), null, null, scope);
    }

    public Map<String, Object> carrierValidateAddress(TransactionScope scope, Map<String, Object> body,
                                                      String idempotencyKey) {
        return call("POST", "/api/v1/integrations/carrier/address/validate", body, idempotencyKey, scope);
    }

    public Map<String, Object> carrierRates(TransactionScope scope, Map<String, Object> body,
                                            String idempotencyKey) {
        return call("POST", "/api/v1/integrations/carrier/rates", body, idempotencyKey, scope);
    }

    public Map<String, Object> carrierCreateLabel(TransactionScope scope, Map<String, Object> body,
                                                  String idempotencyKey) {
        return call("POST", "/api/v1/integrations/carrier/labels", body, idempotencyKey, scope);
    }

    public Map<String, Object> omsStatus(TransactionScope scope, String orderNo) {
        return call("GET", "/api/v1/integrations/oms/orders/" + encode(orderNo), null, null, scope);
    }

    public Map<String, Object> omsCustomizationOptions(TransactionScope scope, String sku) {
        return call("GET", "/api/v1/integrations/oms/customization/options?sku=" + encode(sku),
            null, null, scope);
    }

    public Map<String, Object> omsFapiao(TransactionScope scope, Map<String, Object> body,
                                         String idempotencyKey) {
        return call("POST", "/api/v1/integrations/oms/fapiao", body, idempotencyKey, scope);
    }

    public Map<String, Object> crmIdentityVerify(TransactionScope scope, Map<String, Object> body,
                                                 String idempotencyKey) {
        return call("POST", "/api/v1/integrations/crm/identity-verify", body, idempotencyKey, scope);
    }

    public Map<String, Object> antifraudEvaluate(TransactionScope scope, Map<String, Object> body,
                                                 String idempotencyKey) {
        return call("POST", "/api/v1/integrations/antifraud/evaluate", body, idempotencyKey, scope);
    }

    public Map<String, Object> call(String method, String path, Map<String, Object> body,
                                    String idempotencyKey, TransactionScope scope) {
        if (integrationUrl == null || integrationUrl.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "ce.integration.url is not configured; cannot call integration runtime");
        }
        String url = integrationUrl.replaceAll("/+$", "") + path;
        Map<String, String> headers = headers(scope, idempotencyKey);
        InternalHttpClient.Response response;
        try {
            if ("GET".equalsIgnoreCase(method)) {
                response = InternalHttpClient.get(url, headers, Duration.ofMillis(Math.max(timeoutMs, 100)));
            } else {
                String json = objectMapper.writeValueAsString(body == null ? Map.of() : body);
                response = InternalHttpClient.postJson(url, json, headers,
                    Duration.ofMillis(Math.max(timeoutMs, 100)));
            }
        } catch (InternalHttpClient.InternalHttpException e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Integration Runtime call failed: " + (e.isTimeout() ? "timeout" : e.getMessage()));
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Integration Runtime call failed: " + e.getClass().getSimpleName());
        }
        if (response.status() < 200 || response.status() >= 300) {
            String detail = extractMessage(response.body());
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Integration Runtime rejected " + path + " with HTTP " + response.status()
                    + (detail == null ? "" : ": " + detail));
        }
        try {
            JsonNode root = objectMapper.readTree(response.body() == null || response.body().isBlank()
                ? "{}" : response.body());
            JsonNode data = root.has("data") && !root.get("data").isNull() ? root.get("data") : root;
            if (data == null || data.isMissingNode()) return new LinkedHashMap<>();
            if (data.isObject()) {
                Map<String, Object> out = new LinkedHashMap<>();
                data.fields().forEachRemaining(entry -> out.put(entry.getKey(),
                    entry.getValue().isValueNode() ? (entry.getValue().isNumber() ? entry.getValue().numberValue()
                        : entry.getValue().isBoolean() ? entry.getValue().booleanValue() : entry.getValue().asText())
                        : objectMapper.convertValue(entry.getValue(), Object.class)));
                return out;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("value", objectMapper.convertValue(data, Object.class));
            return out;
        } catch (DcException e) {
            throw e;
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Integration Runtime response was not valid JSON");
        }
    }

    private Map<String, String> headers(TransactionScope scope, String idempotencyKey) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", issueServiceBearer(scope == null ? null : scope.getTenantId()));
        if (scope != null) {
            if (scope.getTenantId() != null) headers.put("X-CE-Tenant-Id", scope.getTenantId());
            if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
            if (scope.getMarketId() != null) headers.put("X-CE-Market-Id", scope.getMarketId());
            if (scope.getSellingEntityId() != null) {
                headers.put("X-CE-Selling-Entity-Id", scope.getSellingEntityId());
            }
        }
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            headers.put("Idempotency-Key", idempotencyKey.trim());
        }
        String traceId = TraceContext.getTraceId().orElse(null);
        if (traceId != null) headers.put(TraceContext.TRACE_ID_HEADER, traceId);
        return headers;
    }

    private String issueServiceBearer(String tenantId) {
        String secret = resolveSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Outbound service JWT signing secret is not configured (minimum 32 bytes)");
        }
        if (tenantId == null || tenantId.isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant is required to issue service token");
        }
        String effectiveIssuer = resolveText("CE_AUTH_ISSUER", "ce.internal.outbound.issuer",
            issuer == null || issuer.isBlank() ? "ce-local-dev" : issuer);
        List<String> roleList = List.of(roles.split(",")).stream()
            .map(String::trim).filter(v -> !v.isEmpty()).toList();
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("commerce-runtime-fulfillment")
                .issuer(effectiveIssuer)
                .audience(audience == null || audience.isBlank() ? "integration-api" : audience)
                .claim("preferred_username", "commerce-runtime-fulfillment")
                .claim("roles", roleList)
                .claim("realm_access", Map.of("roles", roleList))
                .claim("tenant", tenantId)
                .claim("kind", "SERVICE")
                .claim("scope", scope)
                .claim("acr", "mfa")
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(120)))
                .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
            return "Bearer " + jwt.serialize();
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Failed to issue integration service token: " + e.getClass().getSimpleName());
        }
    }

    private String resolveSecret() {
        if (hmacSecret != null && !hmacSecret.isBlank()) return hmacSecret;
        for (String key : new String[]{"CE_SERVICE_AUTH_HMAC_SECRET", "CE_AUTH_HMAC_SECRET",
            "CE_IDENTITY_HMAC_SECRET"}) {
            String value = environment.getProperty(key);
            if (value != null && !value.isBlank()) return value;
        }
        return null;
    }

    private String resolveText(String envKey, String propertyKey, String fallback) {
        String env = environment.getProperty(envKey);
        if (env != null && !env.isBlank()) return env.trim();
        String prop = environment.getProperty(propertyKey);
        if (prop != null && !prop.isBlank()) return prop.trim();
        return fallback;
    }

    private String extractMessage(String body) {
        if (body == null || body.isBlank()) return null;
        try {
            JsonNode root = objectMapper.readTree(body);
            if (root.hasNonNull("message")) return root.path("message").asText();
        } catch (Exception ignored) {
            // ignore non-json error body
        }
        return body.length() > 160 ? body.substring(0, 160) : body;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
