package com.deepcommerce.apps.commerce.rma;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;

@RestController
@Profile("commerce-api")
@RequestMapping("/api/v1/returns")
@RequiredArgsConstructor
public class RmaController {

    private final RmaService rmaService;

    @RequirePermission("oc:care:view|oc:order:view")
    @GetMapping
    public ResponseEntity<?> list(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "orderNo", required = false) String orderNo,
            @RequestParam(name = "search", required = false) String search) {
        try {
            return ResponseEntity.ok(Result.ok(rmaService.list(page, size, status, orderNo, search),
                TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:care:view|oc:order:view")
    @GetMapping("/summary")
    public ResponseEntity<?> summary() {
        try {
            return ResponseEntity.ok(Result.ok(rmaService.summary(), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:care:view|oc:order:view")
    @GetMapping("/order/{orderNo}")
    public ResponseEntity<?> byOrder(@PathVariable String orderNo) {
        try {
            return ResponseEntity.ok(Result.ok(rmaService.byOrder(orderNo), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:care:view|oc:order:view")
    @GetMapping("/{returnNo}")
    public ResponseEntity<?> get(@PathVariable String returnNo) {
        try {
            return ResponseEntity.ok(Result.ok(rmaService.get(returnNo), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:care:handle")
    @PostMapping
    public ResponseEntity<?> create(@RequestBody Map<String, Object> body,
                                    @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        try {
            Map<String, Object> request = body == null ? Map.of() : body;
            Object rawAmount = request.get("refundAmount");
            BigDecimal refundAmount = null;
            if (rawAmount instanceof Number n) {
                refundAmount = BigDecimal.valueOf(n.doubleValue());
            } else if (rawAmount != null && !String.valueOf(rawAmount).isBlank()) {
                try {
                    refundAmount = new BigDecimal(String.valueOf(rawAmount));
                } catch (NumberFormatException e) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST, "refundAmount must be numeric");
                }
            }
            String key = idempotencyKey != null && !idempotencyKey.isBlank()
                ? idempotencyKey.trim()
                : (request.get("idempotencyKey") == null ? null : String.valueOf(request.get("idempotencyKey")));
            RmaService.CreateCommand command = new RmaService.CreateCommand(
                request.get("orderNo") == null ? null : String.valueOf(request.get("orderNo")),
                request.get("returnType") == null ? null : String.valueOf(request.get("returnType")),
                request.get("reason") == null ? null : String.valueOf(request.get("reason")),
                refundAmount,
                request.get("currency") == null ? null : String.valueOf(request.get("currency")),
                key);
            return ResponseEntity.ok(Result.ok(rmaService.create(command), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable Long id) {
        try {
            return ResponseEntity.ok(Result.ok(rmaService.approve(id), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable Long id,
                                    @RequestBody(required = false) Map<String, Object> body) {
        try {
            String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
            return ResponseEntity.ok(Result.ok(rmaService.reject(id, reason), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/schedule-pickup")
    public ResponseEntity<?> schedulePickup(@PathVariable Long id,
                                            @RequestBody(required = false) Map<String, Object> body) {
        try {
            String trackingNo = body == null || body.get("trackingNo") == null
                ? null : String.valueOf(body.get("trackingNo"));
            return ResponseEntity.ok(Result.ok(rmaService.schedulePickup(id, trackingNo), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/receive")
    public ResponseEntity<?> receive(@PathVariable Long id) {
        try {
            return ResponseEntity.ok(Result.ok(rmaService.receive(id), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/inspect")
    public ResponseEntity<?> inspect(@PathVariable Long id,
                                     @RequestBody(required = false) Map<String, Object> body) {
        try {
            String result = body == null || body.get("result") == null ? null : String.valueOf(body.get("result"));
            String note = body == null || body.get("note") == null ? null : String.valueOf(body.get("note"));
            return ResponseEntity.ok(Result.ok(rmaService.inspect(id, result, note), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:care:handle|oc:payment:refund")
    @PostMapping("/{id}/refund")
    public ResponseEntity<?> refund(@PathVariable Long id,
                                    @RequestBody(required = false) Map<String, Object> body,
                                    @RequestHeader(value = "Authorization", required = false) String authorization) {
        try {
            String simulateResult = body == null || body.get("simulateResult") == null
                ? null : String.valueOf(body.get("simulateResult"));
            return ResponseEntity.ok(Result.ok(rmaService.refund(id, simulateResult, authorization),
                TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:care:handle|oc:payment:handle")
    @PostMapping("/{id}/query-refund")
    public ResponseEntity<?> queryRefund(@PathVariable Long id,
                                         @RequestBody(required = false) Map<String, Object> body,
                                         @RequestHeader(value = "Authorization", required = false) String authorization) {
        try {
            String queryResult = body == null || body.get("queryResult") == null
                ? null : String.valueOf(body.get("queryResult"));
            return ResponseEntity.ok(Result.ok(rmaService.queryRefund(id, queryResult, authorization),
                TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/retry-external")
    public ResponseEntity<?> retryExternal(@PathVariable Long id) {
        try {
            return ResponseEntity.ok(Result.ok(rmaService.retryExternal(id), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/close")
    public ResponseEntity<?> close(@PathVariable Long id) {
        try {
            return ResponseEntity.ok(Result.ok(rmaService.close(id), TraceContext.getOrCreate()));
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
                case DOWNSTREAM_ERROR -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status)
                .body(Result.error(dc.getErrorCode().name(), dc.getMessage(), TraceContext.getOrCreate()));
        }
        if (e instanceof IllegalStateException) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
        throw e;
    }
}
