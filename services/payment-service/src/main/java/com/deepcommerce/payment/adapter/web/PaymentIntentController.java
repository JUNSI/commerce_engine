package com.deepcommerce.payment.adapter.web;

import com.deepcommerce.payment.application.service.PaymentIntentService;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/payment-intents")
@RequiredArgsConstructor
public class PaymentIntentController {

    private final PaymentIntentService intentService;

    @RequirePermission("oc:payment:handle")
    @PostMapping
    public Result<Map<String, Object>> create(
            @RequestBody PaymentIntentService.IntentRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        if ((request.getIdempotencyKey() == null || request.getIdempotencyKey().isBlank())
            && idempotencyKey != null && !idempotencyKey.isBlank()) {
            request.setIdempotencyKey(idempotencyKey);
        }
        return Result.ok(intentService.createIntent(request, authorization), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping
    public Result<List<Map<String, Object>>> list(
            @RequestParam(name = "quoteNo", required = false) String quoteNo,
            @RequestParam(name = "orderNo", required = false) String orderNo,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "search", required = false) String search) {
        return Result.ok(intentService.listIntents(quoteNo, orderNo, status, search), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping("/page")
    public Result<Map<String, Object>> page(
            @RequestParam(name = "quoteNo", required = false) String quoteNo,
            @RequestParam(name = "orderNo", required = false) String orderNo,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size) {
        return Result.ok(intentService.pageIntents(quoteNo, orderNo, status, search, page, size),
            TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping("/summary")
    public Result<Map<String, Object>> summary() {
        return Result.ok(intentService.summaryIntents(), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping("/{intentNo}")
    public Result<Map<String, Object>> get(@PathVariable String intentNo) {
        return Result.ok(intentService.getIntent(intentNo), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/{intentNo}/attempts")
    public Result<Map<String, Object>> attempt(
            @PathVariable String intentNo,
            @RequestBody(required = false) PaymentIntentService.AttemptRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        if (request == null) request = new PaymentIntentService.AttemptRequest();
        if ((request.getIdempotencyKey() == null || request.getIdempotencyKey().isBlank())
            && idempotencyKey != null && !idempotencyKey.isBlank()) {
            request.setIdempotencyKey(idempotencyKey);
        }
        return Result.ok(intentService.createAttempt(intentNo, request, authorization), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/{intentNo}/attempts/{attemptNo}/query")
    public Result<Map<String, Object>> queryAttempt(
            @PathVariable String intentNo,
            @PathVariable String attemptNo,
            @RequestBody(required = false) Map<String, Object> body,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String queryResult = body == null || body.get("queryResult") == null
            ? null : String.valueOf(body.get("queryResult"));
        return Result.ok(intentService.queryAttempt(intentNo, attemptNo, queryResult, authorization),
            TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/{intentNo}/query")
    public Result<Map<String, Object>> queryIntent(
            @PathVariable String intentNo,
            @RequestBody(required = false) Map<String, Object> body,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String queryResult = body == null || body.get("queryResult") == null
            ? null : String.valueOf(body.get("queryResult"));
        return Result.ok(intentService.queryAttempt(intentNo, "original", queryResult, authorization),
            TraceContext.getOrCreate());
    }

    @ExceptionHandler(IllegalStateException.class)
    public org.springframework.http.ResponseEntity<Map<String, Object>> handleScope(IllegalStateException e) {
        return org.springframework.http.ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN)
            .body(Map.of("code", "TENANT_SCOPE_REQUIRED", "message", e.getMessage()));
    }
}
