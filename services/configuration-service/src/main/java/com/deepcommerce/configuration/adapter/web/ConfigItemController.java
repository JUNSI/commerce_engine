package com.deepcommerce.configuration.adapter.web;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.configuration.application.service.ConfigItemService;
import com.deepcommerce.configuration.application.service.WorkspaceTokenService;
import com.deepcommerce.configuration.domain.entity.ConfigItem;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.jwt.JwtVerifier;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/config")
@RequiredArgsConstructor
public class ConfigItemController {

    private final ConfigItemService configItemService;
    private final WorkspaceTokenService workspaceTokenService;

    @GetMapping("/effective")
    public Result<List<Map<String, Object>>> effective(
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "maisonId", required = false) String maisonId,
            @RequestParam(value = "channelType", required = false) String channelType,
            @RequestParam(value = "channelInstance", required = false) String channelInstance,
            @RequestParam(value = "boutiqueCode", required = false) String boutiqueCode,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requireToken(authorization);
        String effectiveTenant = tenantId == null || tenantId.isBlank() ? token.tenant() : tenantId;
        if (effectiveTenant == null || !effectiveTenant.equals(token.tenant())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Config tenant does not match authenticated tenant scope");
        }
        String effectiveMaison = maisonId == null || maisonId.isBlank() ? effectiveTenant : maisonId;
        if (tokenMaison(token) != null && !tokenMaison(token).isBlank() && !tokenMaison(token).equals(effectiveMaison)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Config Maison does not match authenticated scope");
        }
        boolean groupScope = isGroupScope(token, effectiveTenant);
        requireGroupBoundary(groupScope, effectiveMaison);
        return Result.ok(configItemService.effective(effectiveTenant,
            effectiveMaison, groupScope ? null : channelType,
            groupScope ? null : channelInstance, groupScope ? null : boutiqueCode, groupScope),
            TraceContext.getOrCreate());
    }

    @GetMapping("/effective-detailed")
    public Result<List<Map<String, Object>>> effectiveDetailed(
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "maisonId", required = false) String maisonId,
            @RequestParam(value = "channelType", required = false) String channelType,
            @RequestParam(value = "channelInstance", required = false) String channelInstance,
            @RequestParam(value = "boutiqueCode", required = false) String boutiqueCode,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requireToken(authorization);
        String effectiveTenant = tenantId == null || tenantId.isBlank() ? token.tenant() : tenantId;
        if (effectiveTenant == null || !effectiveTenant.equals(token.tenant())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Config tenant does not match authenticated tenant scope");
        }
        String effectiveMaison = maisonId == null || maisonId.isBlank() ? effectiveTenant : maisonId;
        if (tokenMaison(token) != null && !tokenMaison(token).isBlank() && !tokenMaison(token).equals(effectiveMaison)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Config Maison does not match authenticated scope");
        }
        boolean groupScope = isGroupScope(token, effectiveTenant);
        requireGroupBoundary(groupScope, effectiveMaison);
        return Result.ok(configItemService.effectiveDetailed(effectiveTenant,
            effectiveMaison, groupScope ? null : channelType,
            groupScope ? null : channelInstance, groupScope ? null : boutiqueCode, groupScope),
            TraceContext.getOrCreate());
    }

    @GetMapping("/definitions")
    public Result<List<Map<String, Object>>> definitions(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requireToken(authorization);
        boolean groupScope = isGroupScope(token, token.tenant());
        return Result.ok(com.deepcommerce.configuration.application.service.ConfigDefinitionRegistry.all().stream()
            .filter(d -> !groupScope || (!d.externalReadOnly() && "GROUP".equalsIgnoreCase(d.ownerLevel())))
            .map(d -> {
                Map<String, Object> m = new java.util.LinkedHashMap<>();
                m.put("key", d.key());
                m.put("ownerLevel", d.ownerLevel());
                m.put("type", d.type());
                m.put("description", d.description());
                m.put("externalReadOnly", d.externalReadOnly());
                m.put("hardConstraint", d.groupHardConstraint());
                m.put("maisonMutable", d.maisonMutable());
                m.put("channelMutable", d.channelMutable());
                m.put("allowedValues", d.allowedValues());
                m.put("defaultValue", d.defaultValue());
                return m;
            }).toList(), TraceContext.getOrCreate());
    }

    @PutMapping("/items")
    public Result<ConfigItem> save(@RequestBody ConfigItem item,
                                   @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requireToken(authorization);
        if (item == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Config item is required");
        }
        String targetTenant = "GROUP".equalsIgnoreCase(item.getScopeLevel()) ? "group" : item.getTenantId();
        if (targetTenant == null || !token.tenant().equals(targetTenant)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Config item scope does not match authenticated tenant scope");
        }
        if (!"GROUP".equalsIgnoreCase(item.getScopeLevel())
            && tokenMaison(token) != null && !tokenMaison(token).isBlank()
            && item.getMaisonId() != null && !item.getMaisonId().isBlank()
            && !tokenMaison(token).equals(item.getMaisonId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Config item Maison does not match authenticated scope");
        }
        return Result.ok(configItemService.save(item), TraceContext.getOrCreate());
    }

    private String tokenMaison(JwtVerifier.VerifiedToken token) {
        if (token == null || token.claims() == null) {
            return null;
        }
        Object value = token.claims().get("maison");
        return value == null ? null : String.valueOf(value);
    }

    private boolean isGroupScope(JwtVerifier.VerifiedToken token, String effectiveTenant) {
        if (effectiveTenant != null && "group".equalsIgnoreCase(effectiveTenant)) {
            return true;
        }
        if (token == null) return false;
        if (token.tenant() != null && "group".equalsIgnoreCase(token.tenant())) {
            return true;
        }
        if (token.claims() != null) {
            Object workspaceType = token.claims().get("workspaceType");
            if (workspaceType != null && "group".equalsIgnoreCase(String.valueOf(workspaceType))) {
                return true;
            }
        }
        return false;
    }

    private void requireGroupBoundary(boolean groupScope, String effectiveMaison) {
        if (groupScope && effectiveMaison != null && !effectiveMaison.isBlank()
            && !"group".equalsIgnoreCase(effectiveMaison)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot read Maison-scoped configuration: " + effectiveMaison);
        }
    }

    private JwtVerifier.VerifiedToken requireToken(String authorization) {
        if (authorization == null || authorization.isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required");
        }
        return workspaceTokenService.verify(authorization);
    }

    @ExceptionHandler(DcException.class)
    public ResponseEntity<Result<Void>> handleDcException(DcException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status)
            .body(Result.error(e.getErrorCode().getCode(), e.getMessage(), TraceContext.getOrCreate()));
    }
}
