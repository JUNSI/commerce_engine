package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.fulfillment.FulfillmentProcessService;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.ServiceScopeGrants;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/orders")
@Profile("commerce-api")
@RequiredArgsConstructor
public class CheckoutOrderEndpoint {

    private final CommerceIdentityVerifier identities;
    private final CommerceOrderAcceptanceService acceptanceService;
    private final FulfillmentProcessService fulfillmentProcessService;

    @RequirePermission("oc:order:handle")
    @PostMapping
    public ResponseEntity<?> create(@RequestHeader("Authorization") String authorization,
                                    @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                    @RequestBody CheckoutOrderInput input) {
        CommerceIdentityVerifier.Caller caller;
        try {
            caller = identities.authenticateService(authorization, ServiceScopeGrants.ORDER_WRITE);
        } catch (IllegalArgumentException e) {
            HttpStatus status = e.getMessage() != null && e.getMessage().startsWith("Service token is missing")
                ? HttpStatus.FORBIDDEN : HttpStatus.UNAUTHORIZED;
            return ResponseEntity.status(status).body(Map.of("code", status.name(), "message", e.getMessage()));
        }
        try {
            TransactionScope scope = TransactionScopeContext.require();
            if (!scope.getTenantId().equals(caller.tenant())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("code", "TENANT_MISMATCH", "message", "Tenant scope does not match authenticated caller"));
            }
            Order order = acceptanceService.accept(caller, input, idempotencyKey);
            OrderRiskDecision risk = acceptanceService
                .findLatestRiskDecision(scope.getTenantId(), order.getOrderNo()).orElse(null);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("orderId", order.getId());
            body.put("orderNo", order.getOrderNo());
            body.put("tenantId", scope.getTenantId());
            body.put("status", order.getStatus());
            body.put("totalAmount", order.getTotalAmount());
            body.put("currency", order.getCurrency());
            body.put("riskDecision", order.getRiskDecision());
            body.put("riskProvider", risk == null ? null : risk.getProvider());
            body.put("riskReason", risk == null ? null : risk.getReason());
            body.put("riskSimulated", risk == null ? null : risk.getSimulated());
            body.put("crmIdentityVerified", order.getCrmIdentityVerified());
            body.put("crmIdentityId", order.getCrmIdentityId());
            HttpStatus status = switch (order.getStatus()) {
                case "REJECTED" -> HttpStatus.UNPROCESSABLE_ENTITY;
                case "PENDING_REVIEW", "RISK_UNAVAILABLE" -> HttpStatus.ACCEPTED;
                default -> HttpStatus.CREATED;
            };
            return ResponseEntity.status(status).body(body);
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case NOT_FOUND, ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case CONFLICT, INVALID_STATE_TRANSITION, CONCURRENT_UPDATE -> HttpStatus.CONFLICT;
                case DETECTION_RISK_REJECT -> HttpStatus.UNPROCESSABLE_ENTITY;
                case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status).body(Map.of("code", e.getErrorCode().name(), "message", e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("code", "TENANT_SCOPE_REQUIRED", "message", e.getMessage()));
        }
    }

    @RequirePermission("oc:payment:handle|oc:order:handle")
    @PostMapping("/{orderNo}/payment-succeeded")
    public ResponseEntity<?> paymentSucceeded(@PathVariable String orderNo,
                                              @RequestHeader("Authorization") String authorization,
                                              @RequestBody(required = false) Map<String, Object> body) {
        CommerceIdentityVerifier.Caller caller;
        try {
            caller = identities.authenticate(authorization).orElseThrow(() -> new IllegalArgumentException("Authentication required"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("code", "UNAUTHORIZED", "message", e.getMessage()));
        }
        try {
            TransactionScope scope = TransactionScopeContext.require();
            if (!scope.getTenantId().equals(caller.tenant())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("code", "TENANT_MISMATCH", "message", "Tenant scope does not match authenticated caller"));
            }
            String paymentNo = body == null || body.get("paymentNo") == null ? null : String.valueOf(body.get("paymentNo"));
            String intentNo = body == null || body.get("intentNo") == null ? null : String.valueOf(body.get("intentNo"));
            Map<String, Object> result = new LinkedHashMap<>(acceptanceService.markOrderPaid(scope, orderNo, paymentNo, intentNo));
            fulfillmentProcessService.onOrderPaid(scope, orderNo, paymentNo, intentNo)
                .ifPresent(process -> {
                    result.put("fulfillmentProcessNo", process.get("processNo"));
                    result.put("fulfillmentStatus", process.get("status"));
                    result.put("omsOrderNo", process.get("omsOrderNo"));
                });
            return ResponseEntity.ok(Result.ok(result, TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case NOT_FOUND, ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case CONFLICT, INVALID_STATE_TRANSITION, CONCURRENT_UPDATE -> HttpStatus.CONFLICT;
                case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status).body(Map.of("code", e.getErrorCode().name(), "message", e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("code", "TENANT_SCOPE_REQUIRED", "message", e.getMessage()));
        }
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/{orderNo}")
    public ResponseEntity<?> getByOrderNo(@PathVariable String orderNo,
                                          @RequestHeader("Authorization") String authorization) {
        CommerceIdentityVerifier.Caller caller;
        try {
            caller = identities.authenticate(authorization).orElseThrow(() -> new IllegalArgumentException("Authentication required"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("code", "UNAUTHORIZED", "message", e.getMessage()));
        }
        try {
            TransactionScope scope = TransactionScopeContext.require();
            if (!scope.getTenantId().equals(caller.tenant())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("code", "TENANT_MISMATCH", "message", "Tenant scope does not match authenticated caller"));
            }
            return ResponseEntity.ok(Result.ok(acceptanceService.readOrder(scope, orderNo), TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND, ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status).body(Map.of("code", e.getErrorCode().name(), "message", e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("code", "TENANT_SCOPE_REQUIRED", "message", e.getMessage()));
        }
    }
}
