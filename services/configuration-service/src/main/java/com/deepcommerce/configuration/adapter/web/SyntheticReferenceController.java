package com.deepcommerce.configuration.adapter.web;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.configuration.application.service.SyntheticReferenceDataService;
import com.deepcommerce.configuration.application.service.WorkspaceTokenService;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.jwt.JwtVerifier;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Set;

/**
 * Non-production synthetic reference data catalog (VS-05). Only enabled when
 * ce.synthetic.enabled=true and authenticated; group/system-admin sessions receive all
 * synthetic maisons, maison sessions receive only their own synthetic scope.
 */
@RestController
@RequestMapping("/api/v1/synthetic")
@RequiredArgsConstructor
public class SyntheticReferenceController {

    private final SyntheticReferenceDataService referenceDataService;
    private final WorkspaceTokenService tokenService;

    @GetMapping("/reference-data")
    public Result<Map<String, Object>> referenceData(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = tokenService.verify(authorization);
        Set<String> roles = token.roles();
        boolean includeAll = "group".equalsIgnoreCase(token.tenant())
            || (roles != null && (roles.contains("sys_admin") || roles.contains("group_admin")));
        Map<String, Object> data = referenceDataService.referenceData(token.tenant(), includeAll);
        return Result.ok(data, TraceContext.getOrCreate());
    }

    @ExceptionHandler(DcException.class)
    public ResponseEntity<Result<Void>> handleDcException(DcException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case FORBIDDEN, UNAUTHORIZED -> HttpStatus.FORBIDDEN;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status)
            .body(Result.error(e.getErrorCode().getCode(), e.getMessage(), TraceContext.getOrCreate()));
    }
}
