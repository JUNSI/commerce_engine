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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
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
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                default -> HttpStatus.SERVICE_UNAVAILABLE;
            };
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }
}
