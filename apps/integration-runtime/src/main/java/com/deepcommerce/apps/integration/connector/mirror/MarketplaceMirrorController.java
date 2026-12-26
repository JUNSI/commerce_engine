package com.deepcommerce.apps.integration.connector.mirror;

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
@RequestMapping("/api/v1/integrations/marketplace2/mirror")
@Profile("integration-api")
@RequiredArgsConstructor
public class MarketplaceMirrorController {

    private final MarketplaceMirrorService service;

    @RequirePermission("ic:adapter:config")
    @PostMapping("/sync")
    public ResponseEntity<?> sync() {
        return execute(() -> service.sync());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping
    public ResponseEntity<?> list(@RequestParam(required = false) String recordType,
                                  @RequestParam(defaultValue = "false") boolean staleOnly) {
        return execute(() -> service.list(recordType, staleOnly));
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/discrepancies")
    public ResponseEntity<?> discrepancies() {
        try {
            return ResponseEntity.ok(Result.ok(Map.of("data", service.discrepancies()), TraceContext.getOrCreate()));
        } catch (DcException e) { return error(e); }
    }

    private ResponseEntity<?> execute(java.util.function.Supplier<Map<String, Object>> action) {
        try {
            return ResponseEntity.ok(Result.ok(action.get(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error("INTERNAL_ERROR", "Marketplace mirror operation failed", TraceContext.getOrCreate()));
        }
    }

    private ResponseEntity<?> error(DcException e) {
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
    }
}
