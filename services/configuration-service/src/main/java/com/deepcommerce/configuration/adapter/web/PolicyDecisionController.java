package com.deepcommerce.configuration.adapter.web;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.configuration.application.service.PolicyDecisionService;
import com.deepcommerce.configuration.application.service.WorkspaceTokenService;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.jwt.JwtVerifier;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/policy-decisions")
@RequiredArgsConstructor
public class PolicyDecisionController {

    private final PolicyDecisionService decisionService;
    private final WorkspaceTokenService workspaceTokenService;

    @PostMapping("/evaluate")
    public Result<Map<String, Object>> evaluate(
            @RequestBody PolicyDecisionService.DecisionRequest request,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-CE-Tenant-Id", required = false) String headerTenant) {
        JwtVerifier.VerifiedToken token = requireToken(authorization);
        verifyTenant(token, headerTenant);
        return Result.ok(decisionService.evaluate(request, token.tenant()), TraceContext.getOrCreate());
    }

    @PostMapping("/compare")
    public Result<Map<String, Object>> compare(
            @RequestBody PolicyDecisionService.DecisionRequest request,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-CE-Tenant-Id", required = false) String headerTenant) {
        JwtVerifier.VerifiedToken token = requireToken(authorization);
        verifyTenant(token, headerTenant);
        return Result.ok(decisionService.compare(request, token.tenant()), TraceContext.getOrCreate());
    }

    private JwtVerifier.VerifiedToken requireToken(String authorization) {
        if (authorization == null || authorization.isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required");
        }
        return workspaceTokenService.verify(authorization);
    }

    private void verifyTenant(JwtVerifier.VerifiedToken token, String headerTenant) {
        if (headerTenant != null && !headerTenant.isBlank() && !headerTenant.equals(token.tenant())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Decision request tenant does not match authenticated tenant scope");
        }
    }

    @ExceptionHandler(DcException.class)
    public ResponseEntity<Result<Void>> handleDcException(DcException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status)
            .body(Result.error(e.getErrorCode().getCode(), e.getMessage(), TraceContext.getOrCreate()));
    }
}
