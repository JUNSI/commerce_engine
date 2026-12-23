package com.deepcommerce.apps.commerce.quote;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.ServiceScopeGrants;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/quotes")
@Profile("commerce-api")
@RequiredArgsConstructor
public class QuoteController {

    private final CommerceIdentityVerifier identities;
    private final QuoteService quoteService;

    @RequirePermission("oc:order:handle")
    @PostMapping
    public ResponseEntity<?> create(@RequestHeader("Authorization") String authorization,
                                    @RequestBody QuoteService.QuoteRequest request) {
        CommerceIdentityVerifier.Caller caller;
        try {
            caller = identities.authenticateService(authorization, ServiceScopeGrants.ORDER_WRITE);
        } catch (IllegalArgumentException e) {
            HttpStatus status = e.getMessage() != null && e.getMessage().startsWith("Service token is missing")
                ? HttpStatus.FORBIDDEN : HttpStatus.UNAUTHORIZED;
            return ResponseEntity.status(status).body(Map.of("code", status.name(), "message", e.getMessage()));
        }
        try {
            TransactionScope scope = TransactionScopeContext.require();
            if (!scope.getTenantId().equals(caller.tenant())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("code", "TENANT_MISMATCH", "message", "Tenant scope does not match authenticated caller"));
            }
            Map<String, Object> view = quoteService.createQuote(caller, request, authorization);
            return ResponseEntity.status(HttpStatus.CREATED).body(Result.ok(view, TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case CONFLICT -> HttpStatus.CONFLICT;
                case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.BAD_REQUEST;
            };
            return ResponseEntity.status(status).body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/price-book")
    public ResponseEntity<?> priceBook() {
        try {
            TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(quoteService.listPriceBook(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = e.getErrorCode() == com.deepcommerce.platform.error.DcErrorCode.FORBIDDEN
                ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST;
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/{quoteNo}")
    public ResponseEntity<?> get(@PathVariable String quoteNo,
                                 @RequestHeader("Authorization") String authorization) {
        CommerceIdentityVerifier.Caller caller;
        try {
            caller = identities.authenticate(authorization).orElseThrow(() -> new IllegalArgumentException("Authentication required"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Result.error("UNAUTHORIZED", e.getMessage(), TraceContext.getOrCreate()));
        }
        try {
            TransactionScope scope = TransactionScopeContext.require();
            if (!scope.getTenantId().equals(caller.tenant())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Result.error("TENANT_MISMATCH", "Tenant scope does not match authenticated caller", TraceContext.getOrCreate()));
            }
            return ResponseEntity.ok(Result.ok(quoteService.getQuote(scope.getTenantId(), quoteNo), TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.BAD_REQUEST;
            };
            return ResponseEntity.status(status).body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        }
    }
}
