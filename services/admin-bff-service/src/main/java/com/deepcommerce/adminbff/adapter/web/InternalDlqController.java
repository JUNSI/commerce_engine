package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.DlqAdminService;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

@RestController
@RequestMapping("/admin/api/v1/internal/dlq")
@RequiredArgsConstructor
public class InternalDlqController {

    private final DlqAdminService service;

    @Value("${ce.admin.internal.service-token:${CE_INTERNAL_SERVICE_TOKEN:}}")
    private String internalServiceToken;

    @PostMapping("/events")
    public Result<Map<String, Object>> ingest(
            @RequestHeader(value = "X-CE-Internal-Token", required = false) String token,
            @RequestBody(required = false) Map<String, Object> body) {
        if (internalServiceToken == null || internalServiceToken.isBlank() || token == null
            || !MessageDigest.isEqual(internalServiceToken.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Internal service authorization is required");
        }
        return Result.ok(service.ingest(body), TraceContext.getOrCreate());
    }
}
