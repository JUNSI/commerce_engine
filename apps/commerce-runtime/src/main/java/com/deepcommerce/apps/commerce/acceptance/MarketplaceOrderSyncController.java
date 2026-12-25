package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.ServiceScopeGrants;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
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
@RequestMapping("/api/v1/orders")
@Profile("commerce-api")
@RequiredArgsConstructor
public class MarketplaceOrderSyncController {

    private final CommerceIdentityVerifier identities;
    private final MarketplaceOrderSyncService syncService;

    @RequirePermission("oc:order:handle")
    @PostMapping("/marketplace-sync")
    public ResponseEntity<?> sync(@RequestHeader("Authorization") String authorization,
                                  @RequestBody(required = false) Map<String, Object> body) {
        try {
            CommerceIdentityVerifier.Caller caller = identities.authenticateService(
                authorization, ServiceScopeGrants.SYNC_WRITE);
            TransactionScope scope = TransactionScopeContext.require();
            if (!scope.getTenantId().equals(caller.tenant())) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Tenant scope does not match authenticated service caller");
            }
            return ResponseEntity.ok(Result.ok(syncService.upsert(scope, body), TraceContext.getOrCreate()));
        } catch (IllegalArgumentException e) {
            HttpStatus status = e.getMessage() != null && e.getMessage().startsWith("Service token is missing")
                ? HttpStatus.FORBIDDEN : HttpStatus.UNAUTHORIZED;
            return ResponseEntity.status(status).body(Map.of("code", status.name(), "message", e.getMessage()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case NOT_FOUND, ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case CONFLICT -> HttpStatus.CONFLICT;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }
}
