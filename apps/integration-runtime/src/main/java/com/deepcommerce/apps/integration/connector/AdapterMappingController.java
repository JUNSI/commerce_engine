package com.deepcommerce.apps.integration.connector;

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
@Profile("integration-api")
@RequestMapping("/api/v1/integrations/mappings")
@RequiredArgsConstructor
public class AdapterMappingController {

    private final AdapterMappingService service;

    @RequirePermission("ic:mapping:view|ic:mapping:edit")
    @GetMapping
    public ResponseEntity<?> list(@RequestParam(required = false) String provider,
                                  @RequestParam(required = false) String direction,
                                  @RequestParam(required = false) String mappingKey) {
        return execute(() -> Result.ok(service.list(provider, direction, mappingKey), TraceContext.getOrCreate()));
    }

    @RequirePermission("ic:mapping:view|ic:mapping:edit")
    @GetMapping("/active")
    public ResponseEntity<?> active(@RequestParam String provider,
                                    @RequestParam String direction,
                                    @RequestParam String mappingKey) {
        return execute(() -> Result.ok(service.active(provider, direction, mappingKey), TraceContext.getOrCreate()));
    }

    @RequirePermission("ic:mapping:edit")
    @PostMapping
    public ResponseEntity<?> create(@RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> ResponseEntity.status(HttpStatus.CREATED)
            .body(Result.ok(service.createDraft(body), TraceContext.getOrCreate())));
    }

    @RequirePermission("ic:mapping:edit")
    @PostMapping("/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable Long id,
                                     @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> Result.ok(service.approve(id, body), TraceContext.getOrCreate()));
    }

    @RequirePermission("ic:mapping:edit")
    @PostMapping("/{id}/activate")
    public ResponseEntity<?> activate(@PathVariable Long id) {
        return execute(() -> Result.ok(service.activate(id), TraceContext.getOrCreate()));
    }

    private ResponseEntity<?> execute(java.util.function.Supplier<Object> action) {
        try {
            Object result = action.get();
            if (result instanceof ResponseEntity<?> response) return response;
            return ResponseEntity.ok(result);
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case CONFLICT, INVALID_STATE_TRANSITION -> HttpStatus.CONFLICT;
                case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error("INTERNAL_ERROR", "Adapter mapping operation failed", TraceContext.getOrCreate()));
        }
    }
}
