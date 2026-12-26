package com.deepcommerce.apps.commerce.continuity;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/continuity")
@Profile("commerce-api")
@RequiredArgsConstructor
public class ContinuityController {

    private final ContinuityService continuityService;

    @RequirePermission("oc:order:view")
    @PostMapping("/evaluate")
    public ResponseEntity<?> evaluate(@RequestBody Map<String, Object> request) {
        try {
            String failureType = request.get("failureType") == null ? null : String.valueOf(request.get("failureType"));
            return ResponseEntity.ok(Result.ok(continuityService.evaluate(failureType, request), TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = e.getErrorCode() == DcErrorCode.FORBIDDEN ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST;
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/pending-requests")
    public ResponseEntity<?> createPending(@RequestBody Map<String, Object> request) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.ok(continuityService.createPending(request), TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = e.getErrorCode() == DcErrorCode.FORBIDDEN ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST;
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/pending-requests/{requestNo}")
    public ResponseEntity<?> get(@PathVariable String requestNo) {
        try {
            return ResponseEntity.ok(Result.ok(
                continuityService.get(TransactionScopeContext.require().getTenantId(), requestNo),
                TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = e.getErrorCode() == DcErrorCode.NOT_FOUND
                ? HttpStatus.NOT_FOUND : e.getErrorCode() == DcErrorCode.FORBIDDEN ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST;
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/pending-requests")
    public ResponseEntity<?> list() {
        try {
            return ResponseEntity.ok(Result.ok(
                continuityService.list(TransactionScopeContext.require().getTenantId()), TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = e.getErrorCode() == DcErrorCode.FORBIDDEN ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST;
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/pending-requests/{requestNo}/resolve")
    public ResponseEntity<?> resolve(@PathVariable String requestNo, @RequestBody(required = false) Map<String, Object> body) {
        try {
            String status = body == null || body.get("status") == null ? "RECOVERED" : String.valueOf(body.get("status"));
            return ResponseEntity.ok(Result.ok(
                continuityService.resolve(TransactionScopeContext.require().getTenantId(), requestNo, status),
                TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = e.getErrorCode() == DcErrorCode.NOT_FOUND
                ? HttpStatus.NOT_FOUND : e.getErrorCode() == DcErrorCode.FORBIDDEN ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST;
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }
}
