package com.deepcommerce.apps.commerce.trace;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/traces")
@Profile("commerce-api")
@RequiredArgsConstructor
public class TraceController {

    private final TraceService traceService;

    @RequirePermission("oc:order:view|av:view")
    @GetMapping
    public ResponseEntity<?> query(@RequestParam(name = "reference", required = false) String reference) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            if (reference == null || reference.isBlank()) {
                return ResponseEntity.badRequest()
                    .body(Result.error("INVALID_REQUEST", "reference is required", TraceContext.getOrCreate()));
            }
            return ResponseEntity.ok(Result.ok(traceService.query(scope.getTenantId(), reference.trim()), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return ResponseEntity.status(e.getErrorCode() == DcErrorCode.FORBIDDEN
                    ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("oc:order:view|av:view")
    @GetMapping("/recent")
    public ResponseEntity<?> recent(@RequestParam(name = "limit", defaultValue = "200") int limit) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            List<Map<String, Object>> events = traceService.recentEvents(scope.getTenantId(), limit);
            return ResponseEntity.ok(Result.ok(Map.of("events", events), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return ResponseEntity.status(e.getErrorCode() == DcErrorCode.FORBIDDEN
                    ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    @RequirePermission("oc:order:handle|oc:payment:handle|oc:payment:refund|av:view")
    @PostMapping("/events")
    public ResponseEntity<?> record(@RequestBody Map<String, Object> body) {
        try {
            VerifiedIdentity identity = VerifiedIdentityContext.get().orElse(null);
            boolean canWriteTrace = identity != null && (identity.hasPermission("oc:order:handle")
                || identity.hasPermission("oc:payment:handle") || identity.hasPermission("oc:payment:refund"));
            if (!canWriteTrace) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Result.error("FORBIDDEN", "Trace event recording requires an operational write permission",
                        TraceContext.getOrCreate()));
            }
            TransactionScope scope = TransactionScopeContext.require();
            String reference = text(body.get("reference"));
            if (reference == null) {
                return ResponseEntity.badRequest()
                    .body(Result.error("INVALID_REQUEST", "reference is required", TraceContext.getOrCreate()));
            }
            Map<String, Object> details = new LinkedHashMap<>();
            if (body.get("details") instanceof Map<?, ?> map) {
                map.forEach((k, v) -> details.put(String.valueOf(k), v));
            }
            if (body.get("orderNo") != null) details.putIfAbsent("orderNo", body.get("orderNo"));
            if (body.get("quoteNo") != null) details.putIfAbsent("quoteNo", body.get("quoteNo"));
            if (body.get("totalAmount") != null) details.putIfAbsent("totalAmount", body.get("totalAmount"));
            TraceEvent event = traceService.record(
                scope.getTenantId(),
                reference,
                text(body.get("source")),
                text(body.get("stage")) == null ? "Custom" : text(body.get("stage")),
                text(body.get("stageKey")) == null ? "custom" : text(body.get("stageKey")),
                text(body.get("status")) == null ? "success" : text(body.get("status")),
                text(body.get("message")),
                details);
            return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.ok(Map.of("eventId", event.getEventKey()), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return ResponseEntity.status(e.getErrorCode() == DcErrorCode.FORBIDDEN
                    ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    private static String text(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }
}
