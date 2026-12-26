package com.deepcommerce.apps.commerce.fulfillment;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@Profile("commerce-api")
@RequestMapping("/api/v1/orders/{orderNo}/fulfillment")
@RequiredArgsConstructor
public class FulfillmentProcessController {

    private final FulfillmentProcessService service;

    @RequirePermission("oc:order:view")
    @GetMapping
    public ResponseEntity<?> get(@PathVariable String orderNo) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return service.findByOrderNo(scope, orderNo)
                .map(v -> ResponseEntity.ok(Result.ok(v, TraceContext.getOrCreate())))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Result.error("NOT_FOUND", "Fulfillment process not found for order: " + orderNo,
                        TraceContext.getOrCreate())));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/start")
    public ResponseEntity<?> start(@PathVariable String orderNo,
                                   @RequestBody(required = false) Map<String, Object> body) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return service.startForOrder(scope, orderNo)
                .map(v -> ResponseEntity.status(HttpStatus.CREATED)
                    .body(Result.ok(v, TraceContext.getOrCreate())))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                    .body(Result.error("NOT_ORCHESTRATED",
                        "Order is not eligible for fulfillment orchestration (risk must be PASS)",
                        TraceContext.getOrCreate())));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/retry")
    public ResponseEntity<?> retry(@PathVariable String orderNo) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(service.retry(scope, orderNo), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/cancel")
    public ResponseEntity<?> cancel(@PathVariable String orderNo,
                                    @RequestBody(required = false) Map<String, Object> body) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
            return ResponseEntity.ok(Result.ok(service.cancel(scope, orderNo, reason), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/modify")
    public ResponseEntity<?> modify(@PathVariable String orderNo,
                                    @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                    @RequestBody(required = false) Map<String, Object> body) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            Object rawChanges = body == null ? null : body.get("changes");
            Map<String, Object> changes = new LinkedHashMap<>();
            if (rawChanges instanceof Map<?, ?> map) {
                map.forEach((k, v) -> changes.put(String.valueOf(k), v));
            } else if (body != null) {
                body.forEach((k, v) -> {
                    if (!List.of("expectedVersion", "reason", "idempotencyKey").contains(k)) changes.put(k, v);
                });
            }
            String key = idempotencyKey == null || idempotencyKey.isBlank()
                ? (body != null && body.get("idempotencyKey") != null ? String.valueOf(body.get("idempotencyKey")) : null)
                : idempotencyKey;
            return ResponseEntity.ok(Result.ok(service.modify(scope, orderNo, changes, key), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/preorder")
    public ResponseEntity<?> preorder(@PathVariable String orderNo,
                                      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                      @RequestBody(required = false) Map<String, Object> body) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(service.preorder(scope, orderNo, body, idempotencyKey),
                TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/preorder/convert")
    public ResponseEntity<?> convertPreorder(@PathVariable String orderNo) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(service.convertPreorder(scope, orderNo), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/preorder/expire")
    public ResponseEntity<?> expirePreorder(@PathVariable String orderNo) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(service.expirePreorder(scope, orderNo), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/partial-cancel")
    public ResponseEntity<?> partialCancel(@PathVariable String orderNo,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                           @RequestBody(required = false) Map<String, Object> body) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(service.partialCancel(scope, orderNo, body, idempotencyKey),
                TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/carrier/retry")
    public ResponseEntity<?> retryCarrier(@PathVariable String orderNo) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(service.retryCarrier(scope, orderNo), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/carrier-status")
    public ResponseEntity<?> carrierStatus(@PathVariable String orderNo) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(service.carrierTrackingStatus(scope, orderNo), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/oms-status")
    public ResponseEntity<?> omsStatus(@PathVariable String orderNo) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(service.refreshOmsStatus(scope, orderNo), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/actions")
    public ResponseEntity<?> actions(@PathVariable String orderNo) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(service.listActions(scope, orderNo), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/callbacks")
    public ResponseEntity<?> callbacks(@PathVariable String orderNo) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(service.callbackEvents(scope, orderNo), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    private ResponseEntity<?> error(RuntimeException e) {
        if (e instanceof DcException dc) {
            HttpStatus status = switch (dc.getErrorCode()) {
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND, ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case CONFLICT, INVALID_STATE_TRANSITION, CONCURRENT_UPDATE -> HttpStatus.CONFLICT;
                case DEPENDENCY_UNAVAILABLE, DOWNSTREAM_ERROR -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status)
                .body(Result.error(dc.getErrorCode().name(), dc.getMessage(), TraceContext.getOrCreate()));
        }
        if (e instanceof IllegalStateException) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(Result.error("INTERNAL_ERROR", "Fulfillment operation failed", TraceContext.getOrCreate()));
    }
}
