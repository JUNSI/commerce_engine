package com.deepcommerce.apps.integration.sync;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/integrations/sync")
@Profile("integration-api")
@RequiredArgsConstructor
public class IntegrationSyncController {

    private final IntegrationSyncService syncService;

    @RequirePermission("ic:adapter:config")
    @PostMapping("/{key}/run")
    public ResponseEntity<?> run(@PathVariable String key,
                                 @RequestBody(required = false) Map<String, Object> body) {
        try {
            String normalized = key == null ? "" : key.trim().toLowerCase();
            Map<String, Object> result = switch (normalized) {
                case "ocp" -> syncService.runOcpSync(TransactionScopeContext.require(), body);
                case "marketplace2", "marketplace" ->
                    syncService.runMarketplaceSync(TransactionScopeContext.require(), body);
                case "oms-inventory", "oms_inventory" ->
                    syncService.runOmsInventorySync(TransactionScopeContext.require(), body);
                default -> throw new DcException(com.deepcommerce.platform.error.DcErrorCode.INVALID_REQUEST,
                    "Unsupported sync key: " + key + " (supported: ocp, marketplace2, oms-inventory)");
            };
            return ResponseEntity.ok(Result.ok(result, TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("ic:adapter:config")
    @PostMapping("/{key}/checkpoint/reset")
    public ResponseEntity<?> resetCheckpoint(@PathVariable String key) {
        try {
            return ResponseEntity.ok(Result.ok(
                syncService.resetCheckpoint(TransactionScopeContext.require(), key), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/conflicts")
    public ResponseEntity<?> conflicts() {
        try {
            return ResponseEntity.ok(Result.ok(
                Map.of("data", syncService.conflicts(TransactionScopeContext.require())), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/status")
    public ResponseEntity<?> status() {
        try {
            return ResponseEntity.ok(Result.ok(
                syncService.status(TransactionScopeContext.require()), TraceContext.getOrCreate()));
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
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case INTERNAL_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status)
            .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
    }
}
