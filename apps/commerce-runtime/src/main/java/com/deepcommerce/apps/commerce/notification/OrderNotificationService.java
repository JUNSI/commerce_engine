package com.deepcommerce.apps.commerce.notification;

import com.deepcommerce.order.domain.entity.Order;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Automatic business-notification dispatcher for order lifecycle events.
 *
 * <p>Fail-soft for the business transaction: notifications are dispatched after commit
 * (never inside the order DB transaction) and a provider/management failure is logged
 * and surfaced to the exception/reconciliation path instead of rolling back a paid or
 * accepted order. When {@code ce.notifications.events.enabled=false} (default) no
 * external call is made. A notification is only dispatched when the order carries an
 * explicit channel/recipient context; no recipient is ever fabricated.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderNotificationService {

    private final ObjectMapper objectMapper;
    private final Environment environment;

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(2))
        .build();

    @Value("${ce.notifications.events.enabled:false}")
    private boolean enabled;

    @Value("${ce.management.url:}")
    private String managementUrl;

    @Value("${ce.internal.outbound.secret:${CE_IDENTITY_HMAC_SECRET:${CE_AUTH_HMAC_SECRET:}}}")
    private String hmacSecret;

    @Value("${ce.internal.outbound.issuer:${CE_AUTH_ISSUER:${KEYCLOAK_ISSUER:ce-local-dev}}}")
    private String issuer;

    @Value("${ce.internal.notification.audience:management-api}")
    private String audience;

    @Value("${ce.internal.notification.roles:integrator}")
    private String roles;

    @Value("${ce.internal.notification.scope:notification:write}")
    private String scope;

    @Value("${ce.notifications.events.timeout-ms:2000}")
    private long timeoutMs;

    public void dispatchAfterCommit(TransactionScope scope, Order order, String eventType,
                                    String subject, String content) {
        if (!enabled || scope == null || order == null) return;
        NotificationCommand command = command(scope, order, eventType, subject, content);
        if (command == null) return;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatch(command);
                }
            });
        } else {
            dispatch(command);
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    private NotificationCommand command(TransactionScope scope, Order order, String eventType,
                                        String subject, String content) {
        String channel = trimToNull(order.getNotificationChannel());
        String recipient = trimToNull(order.getNotificationRecipient());
        if (channel == null || recipient == null) {
            return null;
        }
        String locale = trimToNull(order.getNotificationLocale());
        if (locale == null) locale = "zh-CN";
        String orderNo = order.getOrderNo();
        String finalSubject = subject == null ? "Order " + orderNo + " update" : subject;
        String finalContent = content == null ? "Order " + orderNo + " status: " + eventType : content;
        return new NotificationCommand(scope.getTenantId(), scope.getMaisonId(), scope.getMarketId(),
            scope.getSellingEntityId(), orderNo, channel, recipient, locale, eventType,
            finalSubject, finalContent);
    }

    private void dispatch(NotificationCommand cmd) {
        if (managementUrl == null || managementUrl.isBlank()) {
            log.warn("Order notification {} skipped for {}: ce.management.url is not configured",
                cmd.eventType(), cmd.orderNo());
            return;
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("channel", cmd.channel());
            payload.put("recipient", cmd.recipient());
            payload.put("subject", cmd.subject());
            payload.put("content", cmd.content());
            payload.put("locale", cmd.locale());
            payload.put("referenceNo", cmd.orderNo());
            payload.put("templateCode", "ORDER_" + cmd.eventType());
            Map<String, Object> variables = new LinkedHashMap<>();
            variables.put("orderNo", cmd.orderNo());
            variables.put("eventType", cmd.eventType());
            payload.put("variables", variables);
            String body = objectMapper.writeValueAsString(payload);
            HttpRequest.Builder builder = HttpRequest.newBuilder(
                    URI.create(managementUrl.replaceAll("/+$", "") + "/api/v1/notifications/send"))
                .timeout(Duration.ofMillis(Math.max(timeoutMs, 100)))
                .header("Content-Type", "application/json")
                .header("Authorization", issueServiceBearer(cmd.tenantId()))
                .header("X-CE-Tenant-Id", cmd.tenantId());
            if (cmd.maisonId() != null) builder.header("X-CE-Maison-Id", cmd.maisonId());
            if (cmd.marketId() != null) builder.header("X-CE-Market-Id", cmd.marketId());
            if (cmd.sellingEntityId() != null) builder.header("X-CE-Selling-Entity-Id", cmd.sellingEntityId());
            String traceId = TraceContext.getTraceId().orElse(null);
            if (traceId != null) builder.header(TraceContext.TRACE_ID_HEADER, traceId);
            HttpResponse<String> response = httpClient.send(builder.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                String notificationNo = extractNotificationNo(response.body());
                log.info("Order notification {} dispatched for order {} recipient={} notificationNo={}",
                    cmd.eventType(), cmd.orderNo(), cmd.recipient(), notificationNo);
            } else {
                log.warn("Order notification {} for order {} failed with HTTP {}: {}",
                    cmd.eventType(), cmd.orderNo(), response.statusCode(), truncate(response.body(), 300));
            }
        } catch (Exception e) {
            log.warn("Order notification {} for order {} failed: {}", cmd.eventType(), cmd.orderNo(), e.getMessage());
        }
    }

    private String extractNotificationNo(String body) {
        try {
            JsonNode root = objectMapper.readTree(body == null ? "{}" : body);
            JsonNode data = root.has("data") && !root.get("data").isNull() ? root.get("data") : root;
            return data.path("notificationNo").asText(null);
        } catch (Exception e) {
            return null;
        }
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
        List<String> roleList = List.of(roles.split(",")).stream().map(String::trim).filter(v -> !v.isEmpty()).toList();
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("commerce-runtime-notification")
                .issuer(effectiveIssuer)
                .audience(audience == null || audience.isBlank() ? "management-api" : audience)
                .claim("preferred_username", "commerce-runtime-notification")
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
                "Failed to issue notification service token: " + e.getClass().getSimpleName());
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

    private static String trimToNull(String value) {
        if (value == null) return null;
        String s = value.trim();
        return s.isEmpty() ? null : s;
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private record NotificationCommand(String tenantId, String maisonId, String marketId,
                                       String sellingEntityId, String orderNo, String channel,
                                       String recipient, String locale, String eventType,
                                       String subject, String content) {}
}
