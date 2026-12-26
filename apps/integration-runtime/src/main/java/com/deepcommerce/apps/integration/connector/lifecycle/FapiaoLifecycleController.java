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

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/integrations/fapiao")
@Profile("integration-api")
@RequiredArgsConstructor
public class FapiaoLifecycleController {

    private final FapiaoLifecycleService service;

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/requests")
    public ResponseEntity<?> apply(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                   @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> service.apply(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:view|ic:adapter:operate|oc:order:view")
    @GetMapping("/requests")
    public ResponseEntity<?> list(@RequestParam(required = false) String orderNo) {
        try {
            return ResponseEntity.ok(Result.ok(service.list(orderNo), TraceContext.getOrCreate()));
        } catch (DcException e) { return error(e); }
    }

    @RequirePermission("ic:adapter:view|ic:adapter:operate|oc:order:view")
    @GetMapping("/requests/{requestNo}")
    public ResponseEntity<?> get(@PathVariable String requestNo) {
        return execute(() -> service.get(requestNo));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/requests/{requestNo}/retry")
    public ResponseEntity<?> retry(@PathVariable String requestNo) {
        return execute(() -> service.retry(requestNo));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/requests/{requestNo}/red-flush")
    public ResponseEntity<?> redFlush(@PathVariable String requestNo,
                                      @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> service.redFlush(requestNo, body));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/requests/{requestNo}/reissue")
    public ResponseEntity<?> reissue(@PathVariable String requestNo) {
        return execute(() -> service.reissue(requestNo));
    }

    @RequirePermission("ic:adapter:view|ic:adapter:operate")
    @GetMapping("/requests/{requestNo}/download")
    public ResponseEntity<?> download(@PathVariable String requestNo) {
        return execute(() -> service.download(requestNo));
    }

    private ResponseEntity<?> execute(java.util.function.Supplier<Map<String, Object>> action) {
        try {
            return ResponseEntity.ok(Result.ok(action.get(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error("INTERNAL_ERROR", "Fapiao operation failed", TraceContext.getOrCreate()));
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
}
