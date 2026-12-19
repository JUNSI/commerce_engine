package com.deepcommerce.configuration.adapter.web;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.configuration.application.service.WorkspaceService;
import com.deepcommerce.configuration.application.service.WorkspaceTokenService;
import com.deepcommerce.configuration.domain.entity.Workspace;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.jwt.JwtVerifier;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/workspaces")
@RequiredArgsConstructor
public class WorkspaceController {

    private final WorkspaceService workspaceService;
    private final WorkspaceTokenService tokenService;

    @GetMapping
    public Result<List<Map<String, Object>>> list(@RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = tokenService.verify(authorization);
        List<Map<String, Object>> views = workspaceService.accessibleWorkspaces(token).stream()
            .map(workspaceService::toView)
            .toList();
        return Result.ok(views, TraceContext.getOrCreate());
    }

    @PostMapping("/{workspaceId}/session")
    public Result<Map<String, Object>> session(@PathVariable String workspaceId,
                                              @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = tokenService.verify(authorization);
        Workspace workspace = workspaceService.requireAccessible(token, workspaceId);
        String issued = tokenService.issueWorkspaceToken(token, workspace);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("token", issued);
        body.putAll(workspaceService.sessionView(workspace));
        return Result.ok(body, TraceContext.getOrCreate());
    }

    @PostMapping("/logout")
    public Result<Map<String, Object>> logout() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("loggedOut", true);
        body.put("message", "Client session cleared; discard workspace-scoped bearer token");
        return Result.ok(body, TraceContext.getOrCreate());
    }

    @GetMapping("/{workspaceId}/capabilities")
    public Result<List<Map<String, Object>>> capabilities(@PathVariable String workspaceId,
                                                         @RequestParam(value = "brandId", required = false) String brandId,
                                                         @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = tokenService.verify(authorization);
        Workspace workspace = workspaceService.requireAccessible(token, workspaceId);
        requireCurrentWorkspaceScope(token, workspace);
        return Result.ok(workspaceService.capabilityMatrix(workspaceId, brandId), TraceContext.getOrCreate());
    }

    @GetMapping("/{workspaceId}/brands")
    public Result<List<Map<String, Object>>> brands(@PathVariable String workspaceId,
                                                    @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = tokenService.verify(authorization);
        Workspace workspace = workspaceService.requireAccessible(token, workspaceId);
        requireCurrentWorkspaceScope(token, workspace);
        return Result.ok(workspaceService.brandsFor(workspaceId), TraceContext.getOrCreate());
    }

    /**
     * A workspace-scoped token must not read another workspace's capabilities/brands directly,
     * and a Group-scoped token must switch into a Maison session before reading Maison data.
     * Switching workspaces goes through POST /{workspaceId}/session which issues a fresh token.
     */
    private void requireCurrentWorkspaceScope(JwtVerifier.VerifiedToken token, Workspace targetWorkspace) {
        if (token == null) return;
        String workspaceId = targetWorkspace.getId();
        MappingClaims claims = mappingClaims(token);
        if (claims.scopedWorkspaceId != null && !claims.scopedWorkspaceId.isBlank()
            && !workspaceId.equals(claims.scopedWorkspaceId)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Workspace token is scoped to " + claims.scopedWorkspaceId + "; switch workspace session first");
        }
        boolean groupScopedToken = "group".equalsIgnoreCase(token.tenant())
            || "group".equalsIgnoreCase(claims.workspaceType);
        if (groupScopedToken && !workspaceService.isGroupWorkspace(targetWorkspace)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot read Maison workspace data directly; switch to the Maison workspace session first");
        }
    }

    private MappingClaims mappingClaims(JwtVerifier.VerifiedToken token) {
        if (token == null || token.claims() == null) {
            return new MappingClaims(null, null);
        }
        Object scoped = token.claims().get("workspaceId");
        Object type = token.claims().get("workspaceType");
        return new MappingClaims(scoped == null ? null : String.valueOf(scoped),
            type == null ? null : String.valueOf(type));
    }

    private record MappingClaims(String scopedWorkspaceId, String workspaceType) {}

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
