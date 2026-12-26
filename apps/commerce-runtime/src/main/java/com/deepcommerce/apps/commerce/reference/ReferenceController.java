package com.deepcommerce.apps.commerce.reference;

import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("commerce-api")
@RequestMapping("/api/v1/reference")
@RequiredArgsConstructor
public class ReferenceController {

    private final ReferenceService referenceService;

    @RequirePermission("oc:order:view")
    @GetMapping("/sales-context")
    public ResponseEntity<?> salesContext(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        try {
            return ResponseEntity.ok(Result.ok(
                referenceService.salesContext(authorization, TransactionScopeContext.require()),
                TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/options/{domain}")
    public ResponseEntity<?> options(
            @PathVariable String domain,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "channel", required = false) String channel,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        try {
            return ResponseEntity.ok(Result.ok(
                referenceService.options(domain, q, channel, page, size, authorization,
                    TransactionScopeContext.require()),
                TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    private ResponseEntity<?> error(RuntimeException e) {
        if (e instanceof DcException dc) {
            HttpStatus status = switch (dc.getErrorCode()) {
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                default -> HttpStatus.SERVICE_UNAVAILABLE;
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
