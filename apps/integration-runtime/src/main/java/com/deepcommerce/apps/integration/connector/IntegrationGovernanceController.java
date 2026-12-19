package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.common.web.dto.Result;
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
@RequiredArgsConstructor
@Profile("integration-api")
public class IntegrationGovernanceController {

    private final IntegrationGovernanceService governanceService;

    @GetMapping("/api/v1/integrations/landscape")
    public ResponseEntity<?> landscape() {
        try {
            TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(governanceService.landscape(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @PostMapping("/api/v1/integrations/oms/switch")
    public ResponseEntity<?> switchOms(@RequestBody Map<String, Object> body) {
        try {
            String connectorId = body == null || body.get("connectorId") == null ? null : String.valueOf(body.get("connectorId"));
            return ResponseEntity.ok(Result.ok(governanceService.switchOms(connectorId), TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                default -> HttpStatus.BAD_REQUEST;
            };
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @GetMapping("/api/v1/inventory/sellable")
    public ResponseEntity<?> cachedSellable(
            @RequestParam(value = "sku", required = false) String sku,
            @RequestParam(value = "channel", required = false) String channel,
            @RequestParam(value = "nodeCode", required = false) String nodeCode,
            @RequestParam(value = "sellingEntityId", required = false) String sellingEntityId) {
        try {
            if (sku == null || sku.isBlank()) {
                return ResponseEntity.badRequest()
                    .body(Result.error("INVALID_REQUEST", "sku is required", TraceContext.getOrCreate()));
            }
            return ResponseEntity.ok(Result.ok(
                governanceService.cachedSellable(sku, channel, nodeCode, sellingEntityId), TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                default -> HttpStatus.BAD_REQUEST;
            };
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @PostMapping("/api/v1/inventory/availability")
    public ResponseEntity<?> availability(@RequestBody Map<String, Object> body) {
        try {
            return ResponseEntity.ok(Result.ok(governanceService.queryAvailability(body), TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                default -> HttpStatus.BAD_REQUEST;
            };
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }
}
