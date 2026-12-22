package com.deepcommerce.apps.integration.masterdata;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@Profile("integration-api")
public class MasterDataProjectionController {

    private final MasterDataProjectionService projectionService;

    @RequirePermission("oc:order:view|oc:customer:view|ic:adapter:view")
    @GetMapping("/api/v1/integrations/master-data/sales-context")
    public ResponseEntity<?> salesContext() {
        try {
            return ResponseEntity.ok(Result.ok(projectionService.salesContext(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/integrations/master-data/status")
    public ResponseEntity<?> status() {
        try {
            return ResponseEntity.ok(Result.ok(projectionService.status(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("oc:order:view|oc:customer:view|ic:adapter:view")
    @GetMapping("/api/v1/integrations/master-data/{domain}")
    public ResponseEntity<?> domain(@PathVariable String domain,
                                    @RequestParam(name = "q", required = false) String q,
                                    @RequestParam(name = "channel", required = false) String channel,
                                    @RequestParam(name = "page", defaultValue = "0") int page,
                                    @RequestParam(name = "size", defaultValue = "0") int size) {
        try {
            return ResponseEntity.ok(Result.ok(projectionService.domain(domain, q, channel, page, size), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    private ResponseEntity<?> errorResponse(DcException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status)
            .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
    }
}
