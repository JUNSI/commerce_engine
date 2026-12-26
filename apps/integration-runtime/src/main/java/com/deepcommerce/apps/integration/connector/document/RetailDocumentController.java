package com.deepcommerce.apps.integration.connector.document;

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

/**
 * Active-runtime retail documents / certificates API. Queries are read-only and fail
 * closed when scope is missing; issue/void/download are audited.
 */
@RestController
@RequestMapping("/api/v1/integrations/documents")
@Profile("integration-api")
@RequiredArgsConstructor
public class RetailDocumentController {

    private final RetailDocumentService service;

    @RequirePermission("ic:adapter:operate|oc:order:handle")
    @PostMapping
    public ResponseEntity<?> issue(@RequestBody(required = false) Map<String, Object> body) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.ok(service.issue(body), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (RuntimeException e) {
            return internal();
        }
    }

    @RequirePermission("ic:adapter:view|ic:adapter:operate|oc:order:view")
    @GetMapping
    public ResponseEntity<?> list(@RequestParam(required = false) String orderNo,
                                  @RequestParam(required = false) String customerId,
                                  @RequestParam(required = false) String documentType) {
        try {
            return ResponseEntity.ok(Result.ok(service.list(orderNo, customerId, documentType), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (RuntimeException e) {
            return internal();
        }
    }

    @RequirePermission("ic:adapter:view|ic:adapter:operate|oc:order:view")
    @GetMapping("/{documentNo}")
    public ResponseEntity<?> get(@PathVariable String documentNo) {
        try {
            return ResponseEntity.ok(Result.ok(service.get(documentNo), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (RuntimeException e) {
            return internal();
        }
    }

    @RequirePermission("ic:adapter:view|ic:adapter:operate|oc:order:view")
    @GetMapping("/{documentNo}/verify")
    public ResponseEntity<?> verify(@PathVariable String documentNo) {
        try {
            return ResponseEntity.ok(Result.ok(service.verify(documentNo), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (RuntimeException e) {
            return internal();
        }
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/{documentNo}/void")
    public ResponseEntity<?> voidDocument(@PathVariable String documentNo,
                                          @RequestBody(required = false) Map<String, Object> body) {
        try {
            String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
            return ResponseEntity.ok(Result.ok(service.voidDocument(documentNo, reason), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (RuntimeException e) {
            return internal();
        }
    }

    @RequirePermission("ic:adapter:view|ic:adapter:operate|oc:order:view")
    @PostMapping("/{documentNo}/download")
    public ResponseEntity<?> download(@PathVariable String documentNo) {
        try {
            return ResponseEntity.ok(Result.ok(service.download(documentNo), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (RuntimeException e) {
            return internal();
        }
    }

    private ResponseEntity<?> error(DcException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT, INVALID_STATE_TRANSITION -> HttpStatus.CONFLICT;
            case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status)
            .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
    }

    private ResponseEntity<?> internal() {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(Result.error("INTERNAL_ERROR", "Retail document operation failed", TraceContext.getOrCreate()));
    }
}
