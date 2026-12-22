package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Internal token-protected pull endpoint for Admin BFF unified audit ingestion. Not exposed
 * under /api/v1 and does not require user JWT; only the shared internal service token is accepted.
 */
@RestController
@Profile("integration-api")
@RequiredArgsConstructor
public class IntegrationAuditInternalController {

    private final IntegrationAuditBridge auditBridge;

    @Value("${ce.internal.service-token:}")
    private String internalToken;

    @GetMapping("/internal/integrations/audit-events")
    public ResponseEntity<?> recentEvents(
            @RequestHeader(value = "X-Internal-Service-Token", required = false) String token,
            @RequestParam(value = "limit", defaultValue = "100") int limit) {
        String configured = internalToken == null ? "" : internalToken;
        if (configured.isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Internal audit pull endpoint is not configured");
        }
        String supplied = token == null ? "" : token;
        if (!MessageDigest.isEqual(supplied.getBytes(StandardCharsets.UTF_8),
                configured.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Result.error("UNAUTHORIZED", "Invalid internal service token", TraceContext.getOrCreate()));
        }
        return ResponseEntity.ok(Result.ok(auditBridge.recentEvents(limit), TraceContext.getOrCreate()));
    }
}
