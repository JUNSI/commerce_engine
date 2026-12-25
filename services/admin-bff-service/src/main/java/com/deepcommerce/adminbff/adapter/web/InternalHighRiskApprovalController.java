package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.HighRiskApprovalService;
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
@RequestMapping("/admin/api/v1/internal/high-risk-approvals")
@RequiredArgsConstructor
public class InternalHighRiskApprovalController {

    private final HighRiskApprovalService service;

    @Value("${ce.admin.internal.service-token:${CE_INTERNAL_SERVICE_TOKEN:}}")
    private String internalServiceToken;

    @PostMapping("/check")
    public Result<Map<String, Object>> check(
            @RequestHeader(value = "X-CE-Internal-Token", required = false) String token,
            @RequestBody(required = false) Map<String, Object> body) {
        if (internalServiceToken == null || internalServiceToken.isBlank() || token == null
            || !MessageDigest.isEqual(internalServiceToken.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Internal service authorization is required");
        }
        String actionType = text(body, "actionType");
        String targetType = text(body, "targetType");
        String targetId = text(body, "targetId");
        return Result.ok(service.check(actionType, targetType, targetId), TraceContext.getOrCreate());
    }

    private static String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String s = String.valueOf(body.get(key)).trim();
        return s.isEmpty() ? null : s;
    }
}
