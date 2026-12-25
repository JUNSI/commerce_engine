package com.deepcommerce.apps.commerce.fulfillment;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.ServiceScopeGrants;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Internal receiver for OMS callbacks forwarded by integration-runtime. Exempt from
 * OwnershipEnforcementFilter (/callbacks/**); validates a short-lived service JWT and
 * reconstructs the transaction scope from verified caller tenant + signed scope headers.
 */
@RestController
@Profile("commerce-api")
@RequestMapping("/callbacks/oms")
@RequiredArgsConstructor
public class OmsCallbackController {

    private final CommerceIdentityVerifier identities;
    private final FulfillmentProcessService fulfillmentService;
    private final ObjectMapper objectMapper;

    @PostMapping("/{provider}")
    public ResponseEntity<?> receive(@PathVariable String provider,
                                     @RequestHeader(value = "Authorization", required = false) String authorization,
                                     @RequestHeader(value = "X-CE-Tenant-Id", required = false) String headerTenant,
                                     @RequestHeader(value = "X-CE-Maison-Id", required = false) String maisonId,
                                     @RequestHeader(value = "X-CE-Market-Id", required = false) String marketId,
                                     @RequestHeader(value = "X-CE-Selling-Entity-Id", required = false) String sellingEntityId,
                                     @RequestHeader(value = "X-CE-Event-Id", required = false) String headerEventId,
                                     @RequestBody(required = false) String rawBody,
                                     HttpServletRequest request) {
        java.util.Optional<TransactionScope> old = TransactionScopeContext.get();
        try {
            CommerceIdentityVerifier.Caller caller = identities.authenticateService(
                authorization == null ? "" : authorization, ServiceScopeGrants.ORDER_WRITE);
            if (rawBody == null || rawBody.isBlank()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Callback body is required");
            }
            JsonNode root;
            try {
                root = objectMapper.readTree(rawBody);
            } catch (Exception e) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Callback body must be valid JSON");
            }
            JsonNode data = root.has("data") && root.get("data").isObject() ? root.get("data") : root;
            String payloadTenant = text(data, "tenantId");
            if (payloadTenant != null && !payloadTenant.equals(caller.tenant())) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Callback tenant does not match authenticated service caller");
            }
            if (headerTenant != null && !headerTenant.isBlank() && !headerTenant.equals(caller.tenant())) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Callback tenant header does not match authenticated service caller");
            }
            TransactionScope scope = TransactionScope.builder()
                .tenantId(caller.tenant())
                .maisonId(blankToNull(maisonId))
                .marketId(blankToNull(marketId))
                .sellingEntityId(blankToNull(sellingEntityId))
                .build();
            TransactionScopeContext.set(scope);
            Map<String, Object> payload = new LinkedHashMap<>();
            data.fields().forEachRemaining(e -> payload.put(e.getKey(),
                e.getValue().isValueNode() ? (e.getValue().isNumber() ? e.getValue().numberValue()
                    : e.getValue().isBoolean() ? e.getValue().booleanValue() : e.getValue().asText())
                    : objectMapper.convertValue(e.getValue(), Object.class)));
            String eventId = firstNonBlank(text(data, "eventId"), headerEventId);
            String orderNo = firstNonBlank(text(data, "orderNo"), text(data, "externalOrderNumber"));
            String externalOrderNo = firstNonBlank(text(data, "externalOrderNo"), text(data, "omsOrderNo"));
            String externalStatus = firstNonBlank(text(data, "status"), text(data, "orderStatus"));
            Map<String, Object> result = fulfillmentService.handleOmsCallback(scope, provider, eventId,
                externalOrderNo, orderNo, externalStatus, payload, rawBody);
            return ResponseEntity.ok(Result.ok(result, TraceContext.getOrCreate()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Result.error("UNAUTHORIZED", e.getMessage(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case CONFLICT -> HttpStatus.CONFLICT;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case NOT_FOUND, ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
                case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error("INTERNAL_ERROR", "OMS callback processing failed", TraceContext.getOrCreate()));
        } finally {
            if (old.isEmpty()) TransactionScopeContext.clear();
            else TransactionScopeContext.set(old.get());
        }
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) return null;
        String value = node.path(field).asText();
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
