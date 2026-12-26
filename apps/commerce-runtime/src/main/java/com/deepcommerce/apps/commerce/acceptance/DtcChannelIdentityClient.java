package com.deepcommerce.apps.commerce.acceptance;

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

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Commerce Runtime -> Management Runtime channel/device identity validation client.
 *
 * <p>Management Runtime is the single writer/owner of channel clients and device bindings.
 * The DTC ingress calls these validation endpoints with a short-lived service JWT and the
 * current tenant/Maison/selling-entity scope. Any unavailable/invalid response fails closed.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DtcChannelIdentityClient {

    private final ObjectMapper objectMapper;
    private final Environment environment;

    @Value("${ce.management.url:}")
    private String managementUrl;

    @Value("${ce.internal.outbound.secret:${CE_IDENTITY_HMAC_SECRET:${CE_AUTH_HMAC_SECRET:}}}")
    private String hmacSecret;

    @Value("${ce.internal.outbound.issuer:${CE_AUTH_ISSUER:${KEYCLOAK_ISSUER:ce-local-dev}}}")
    private String issuer;

    @Value("${ce.internal.channel-identity.audience:management-api}")
    private String audience;

    @Value("${ce.internal.channel-identity.roles:integrator}")
    private String roles;

    @Value("${ce.internal.channel-identity.scope:channel:validate}")
    private String scope;

    @Value("${ce.internal.channel-identity.timeout-ms:2000}")
    private long timeoutMs;

    public Map<String, Object> validateClient(TransactionScope txScope, Map<String, Object> body) {
        return call("/api/v1/identity/access/validate", body, txScope, "channel client");
    }

    public Map<String, Object> validateDevice(TransactionScope txScope, Map<String, Object> body) {
        return call("/api/v1/identity/access/devices/validate", body, txScope, "device binding");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> call(String path, Map<String, Object> body, TransactionScope txScope, String subject) {
        if (managementUrl == null || managementUrl.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "ce.management.url is not configured; cannot validate " + subject);
        }
        try {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Authorization", issueServiceBearer(txScope == null ? null : txScope.getTenantId()));
            headers.put("X-CE-Tenant-Id", txScope == null ? "" : nullToEmpty(txScope.getTenantId()));
            if (txScope != null && txScope.getMaisonId() != null) headers.put("X-CE-Maison-Id", txScope.getMaisonId());
            if (txScope != null && txScope.getMarketId() != null) headers.put("X-CE-Market-Id", txScope.getMarketId());
            if (txScope != null && txScope.getSellingEntityId() != null) {
                headers.put("X-CE-Selling-Entity-Id", txScope.getSellingEntityId());
            }
            String traceId = TraceContext.getTraceId().orElse(null);
            if (traceId != null) headers.put(TraceContext.TRACE_ID_HEADER, traceId);
            String url = managementUrl.replaceAll("/+$", "") + path;
            InternalHttpClient.Response response = InternalHttpClient.postJson(url,
                objectMapper.writeValueAsString(body == null ? Map.of() : body), headers,
                Duration.ofMillis(Math.max(timeoutMs, 100)));
            if (response.status() >= 200 && response.status() < 300) {
                return unwrap(response.body());
            }
            String message = extractMessage(response.body());
            if (response.status() == 429) {
                throw new DcException(DcErrorCode.CONFLICT,
                    "Channel client rate limit exceeded" + (message == null ? "" : ": " + message));
            }
            if (response.status() == 403 || response.status() == 401) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Channel identity rejected for " + subject + (message == null ? "" : ": " + message));
            }
            if (response.status() == 400) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Channel identity validation invalid" + (message == null ? "" : ": " + message));
            }
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Management runtime rejected " + subject + " validation: HTTP " + response.status());
        } catch (DcException e) {
            throw e;
        } catch (InternalHttpClient.InternalHttpException e) {
            log.warn("Channel identity validation failed for {}: {}", subject, e.getMessage());
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Channel identity validation unavailable: " + e.getMessage());
        } catch (Exception e) {
            log.warn("Channel identity validation error for {}: {}", subject, e.getMessage());
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Channel identity validation failed: " + e.getClass().getSimpleName());
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> unwrap(String body) throws Exception {
        JsonNode root = objectMapper.readTree(body == null || body.isBlank() ? "{}" : body);
        JsonNode data = root.has("data") && !root.get("data").isNull() ? root.get("data") : root;
        return objectMapper.convertValue(data, Map.class);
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

    private String issueServiceBearer(String tenantId) {
        String secret = resolveSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Outbound service JWT signing secret is not configured (minimum 32 bytes)");
        }
        if (tenantId == null || tenantId.isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant is required to issue service token");
        }
        String effectiveIssuer = environment.getProperty("CE_AUTH_ISSUER");
        if (effectiveIssuer == null || effectiveIssuer.isBlank()) effectiveIssuer = issuer;
        if (effectiveIssuer == null || effectiveIssuer.isBlank()) effectiveIssuer = "ce-local-dev";
        List<String> roleList = List.of(roles.split(",")).stream()
            .map(String::trim).filter(v -> !v.isEmpty()).toList();
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("commerce-runtime-dtc-channel-identity")
                .issuer(effectiveIssuer)
                .audience(audience == null || audience.isBlank() ? "management-api" : audience)
                .claim("preferred_username", "commerce-runtime-dtc-channel-identity")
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
                "Failed to issue channel identity service token: " + e.getClass().getSimpleName());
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

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
