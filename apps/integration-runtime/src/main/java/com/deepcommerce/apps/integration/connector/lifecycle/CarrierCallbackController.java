package com.deepcommerce.apps.integration.connector.lifecycle;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@Profile("integration-api")
@RequiredArgsConstructor
public class CarrierCallbackController {

    private final CarrierCallbackService callbackService;

    @PostMapping("/callbacks/carrier/{provider}")
    public ResponseEntity<?> receive(@PathVariable String provider,
                                     @RequestHeader(value = "X-Carrier-Signature", required = false) String signature,
                                     @RequestHeader(value = "X-Carrier-Timestamp", required = false) String timestamp,
                                     @RequestHeader(value = "X-CE-Tenant-Id", required = false) String tenantHeader,
                                     @RequestBody(required = false) String rawBody) {
        try {
            return ResponseEntity.ok(Result.ok(callbackService.handle(provider, rawBody, signature, timestamp, tenantHeader),
                TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error("INTERNAL_ERROR", "Carrier callback failed", TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/integrations/carrier/tracking-events")
    public ResponseEntity<?> events(@RequestParam(required = false) String trackingNo,
                                    @RequestParam(defaultValue = "false") boolean anomalyOnly) {
        try {
            String tenantId = TransactionScopeContext.require().getTenantId();
            List<Map<String, Object>> rows = callbackService.eventsForTenant(tenantId, trackingNo, anomalyOnly);
            return ResponseEntity.ok(Result.ok(Map.of("data", rows, "total", rows.size()), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/integrations/carrier/anomalies")
    public ResponseEntity<?> anomalies() {
        try {
            String tenantId = TransactionScopeContext.require().getTenantId();
            List<Map<String, Object>> rows = callbackService.eventsForTenant(tenantId, null, true);
            return ResponseEntity.ok(Result.ok(Map.of("data", rows, "total", rows.size()), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    private ResponseEntity<?> error(DcException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case CONFLICT -> HttpStatus.CONFLICT;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status)
            .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
    }
}
