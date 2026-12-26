package com.deepcommerce.payment.adapter.web;

import com.deepcommerce.payment.application.service.PaymentRefundService;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/refunds")
@RequiredArgsConstructor
public class PaymentRefundController {

    private final PaymentRefundService refundService;

    @RequirePermission("oc:payment:refund")
    @PostMapping
    public Result<Map<String, Object>> create(
            @RequestBody PaymentRefundService.RefundRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        if (request != null && (request.getIdempotencyKey() == null || request.getIdempotencyKey().isBlank())
            && idempotencyKey != null && !idempotencyKey.isBlank()) {
            request.setIdempotencyKey(idempotencyKey);
        }
        return Result.ok(refundService.createRefund(request, idempotencyKey, authorization), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping
    public Result<List<Map<String, Object>>> list(
            @RequestParam(name = "orderNo", required = false) String orderNo,
            @RequestParam(name = "rmaNo", required = false) String rmaNo,
            @RequestParam(name = "intentNo", required = false) String intentNo) {
        return Result.ok(refundService.listRefunds(orderNo, rmaNo, intentNo), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping("/{refundNo}")
    public Result<Map<String, Object>> get(@PathVariable String refundNo) {
        return Result.ok(refundService.getRefund(refundNo), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/{refundNo}/query")
    public Result<Map<String, Object>> query(
            @PathVariable String refundNo,
            @RequestBody(required = false) Map<String, Object> body,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String queryResult = body == null || body.get("queryResult") == null
            ? null : String.valueOf(body.get("queryResult"));
        return Result.ok(refundService.queryRefund(refundNo, queryResult, authorization), TraceContext.getOrCreate());
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> handleScope(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(Map.of("code", "TENANT_SCOPE_REQUIRED", "message", e.getMessage()));
    }
}
