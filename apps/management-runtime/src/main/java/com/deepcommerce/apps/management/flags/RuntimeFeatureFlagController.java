package com.deepcommerce.apps.management.flags;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/feature-flags")
@RequiredArgsConstructor
public class RuntimeFeatureFlagController {

    private final RuntimeFeatureFlagService service;

    @RequirePermission("sc:config:view|dc:dashboard:view")
    @GetMapping
    public ResponseEntity<?> list() {
        return execute(() -> Result.ok(service.list(), TraceContext.getOrCreate()));
    }

    @RequirePermission("sc:config:edit")
    @PostMapping
    public ResponseEntity<?> upsert(@RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> Result.ok(service.upsert(body), TraceContext.getOrCreate()));
    }

    @RequirePermission("sc:config:view|sc:config:edit|dc:dashboard:view")
    @GetMapping("/evaluate")
    public ResponseEntity<?> evaluate(@RequestParam String flagKey,
                                      @RequestParam(required = false) String channel,
                                      @RequestParam(required = false) String userId) {
        return execute(() -> Result.ok(service.evaluate(flagKey, channel, userId), TraceContext.getOrCreate()));
    }

    @RequirePermission("sc:config:view|dc:dashboard:view")
    @GetMapping("/history")
    public ResponseEntity<?> history(@RequestParam(required = false) String flagKey) {
        return execute(() -> Result.ok(service.history(flagKey), TraceContext.getOrCreate()));
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/rollback")
    public ResponseEntity<?> rollback(@RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> Result.ok(service.rollback(
            body == null || body.get("flagKey") == null ? null : String.valueOf(body.get("flagKey")),
            body == null || body.get("channel") == null ? null : String.valueOf(body.get("channel")),
            body != null && body.get("versionNo") instanceof Number n ? n.intValue() : null,
            body == null || body.get("maisonId") == null ? null : String.valueOf(body.get("maisonId"))),
            TraceContext.getOrCreate()));
    }

    @RequirePermission("sc:config:view|dc:dashboard:view")
    @GetMapping("/drift")
    public ResponseEntity<?> drift() {
        return execute(() -> Result.ok(service.drift(), TraceContext.getOrCreate()));
    }

    private ResponseEntity<?> execute(java.util.function.Supplier<Result<?>> action) {
        try {
            return ResponseEntity.ok(action.get());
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
        }
    }
}
