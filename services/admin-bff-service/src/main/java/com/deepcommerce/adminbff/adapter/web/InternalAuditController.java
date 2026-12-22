package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/**
 * Internal, token-protected audit ingestion endpoint for owning services (e.g. Saga
 * orchestrator, management runtime) to append governance events into the unified audit
 * ledger. It lives outside the public Admin API prefix and is never exposed to browsers.
 */
@Slf4j
@RestController
@RequestMapping("/internal/audit")
@RequiredArgsConstructor
public class InternalAuditController {

    private final AuditService auditService;

    @Value("${ce.internal.service-token:${CE_INTERNAL_SERVICE_TOKEN:}}")
    private String internalToken;

    @PostMapping("/events")
    public Result<Map<String, Object>> ingest(@RequestHeader(value = "X-Internal-Service-Token", required = false) String token,
                                              @RequestBody Map<String, Object> payload) {
        requireInternalToken(token);
        String entityType = required(payload, "entityType");
        String action = required(payload, "action");
        AuditLog entry = new AuditLog();
        entry.setEntityType(entityType);
        entry.setEntityId(text(payload.get("entityId"), "-"));
        entry.setAction(action);
        entry.setOperator(text(payload.get("operator"), "system"));
        entry.setOperatorId(text(payload.get("operatorId"), null));
        entry.setResult(text(payload.get("result"), "SUCCESS"));
        entry.setBeforeSnapshot(text(payload.get("beforeSnapshot"), null));
        entry.setAfterSnapshot(text(payload.get("afterSnapshot"), null));
        entry.setRequestPath(text(payload.get("requestPath"), "internal:audit-ingest"));
        entry.setIpAddress(text(payload.get("ipAddress"), null));
        entry.setUserAgent(text(payload.get("userAgent"), null));
        entry.setTraceId(text(payload.get("traceId"), TraceContext.getOrCreate()));
        entry.setTenantId(text(payload.get("tenantId"), null));
        entry.setWorkspaceId(text(payload.get("workspaceId"), null));
        auditService.record(entry);
        return Result.ok(Map.of("recorded", true, "entityType", entityType, "action", action), TraceContext.getOrCreate());
    }

    private void requireInternalToken(String supplied) {
        if (internalToken == null || internalToken.isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Internal audit ingestion is not configured");
        }
        if (supplied == null || !MessageDigest.isEqual(
                supplied.getBytes(StandardCharsets.UTF_8), internalToken.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid internal service token");
        }
    }

    private String required(Map<String, Object> payload, String key) {
        String value = text(payload.get(key), null);
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, key + " is required");
        }
        return value;
    }

    private String text(Object value, String fallback) {
        if (value == null) return fallback;
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? fallback : text;
    }
}
