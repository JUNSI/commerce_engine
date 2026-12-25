package com.deepcommerce.apps.integration.connector.lifecycle;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/integrations/crm/customers")
@Profile("integration-api")
@RequiredArgsConstructor
public class CrmCustomerController {

    private final CrmCustomerService service;

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/{customerId}/refresh")
    public ResponseEntity<?> refresh(@PathVariable String customerId) {
        return execute(() -> service.refresh(customerId));
    }

    @RequirePermission("ic:adapter:view|ic:adapter:operate")
    @GetMapping("/{customerId}/360")
    public ResponseEntity<?> get360(@PathVariable String customerId,
                                    @RequestParam(defaultValue = "false") boolean refresh) {
        return execute(() -> service.get360(customerId, refresh));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/{customerId}/consent")
    public ResponseEntity<?> consent(@PathVariable String customerId,
                                     @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> service.syncConsent(customerId, body));
    }

    private ResponseEntity<?> execute(java.util.function.Supplier<Map<String, Object>> action) {
        try {
            return ResponseEntity.ok(Result.ok(action.get(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case CONFLICT -> HttpStatus.CONFLICT;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error("INTERNAL_ERROR", "CRM customer operation failed", TraceContext.getOrCreate()));
        }
    }
}
