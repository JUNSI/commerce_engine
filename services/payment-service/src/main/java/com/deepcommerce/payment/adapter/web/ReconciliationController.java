package com.deepcommerce.payment.adapter.web;

import com.deepcommerce.payment.application.service.ReconciliationService;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/reconciliation")
@RequiredArgsConstructor
public class ReconciliationController {

    private final ReconciliationService reconciliationService;

    @RequirePermission("ic:rec:handle")
    @PostMapping("/statements")
    public Result<Map<String, Object>> importStatement(
            @RequestBody ReconciliationService.StatementRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        if (request != null && (request.getIdempotencyKey() == null || request.getIdempotencyKey().isBlank())
            && idempotencyKey != null && !idempotencyKey.isBlank()) {
            request.setIdempotencyKey(idempotencyKey);
        }
        return Result.ok(reconciliationService.importStatement(request, idempotencyKey), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:handle|ic:rec:view|av:view")
    @GetMapping("/records")
    public Result<Map<String, Object>> listRecords(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "search", required = false) String search) {
        return Result.ok(reconciliationService.listRecords(page, size, status, search), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:handle|ic:rec:view|av:view")
    @GetMapping("/summary")
    public Result<Map<String, Object>> summary() {
        return Result.ok(reconciliationService.summary(), TraceContext.getOrCreate());
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> handleScope(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(Map.of("code", "TENANT_SCOPE_REQUIRED", "message", e.getMessage()));
    }
}
