package com.deepcommerce.adminbff.infrastructure.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/**
 * Injects ABAC scope constraints into downstream query parameters.
 * Returns 403 if user attempts to query outside their scope.
 */
@Slf4j
@Component
public class AbacQueryFilter {

    public Map<String, String[]> apply(Map<String, String[]> params, String permissionPrefix) {
        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getUserId() == null) {
            return params;
        }

        // sys_admin bypasses ABAC
        if (ctx.hasRole("sys_admin")) {
            return params;
        }

        // Only apply to ABAC-covered permissions
        if (!isAbacCovered(permissionPrefix)) {
            return params;
        }

        // Validate store filter against scope
        String[] storeParams = params.get("storeCode");
        if (storeParams != null && storeParams.length > 0) {
            Set<String> scope = ctx.getStoreScope();
            if (!scope.isEmpty()) {
                for (String s : storeParams) {
                    if (!scope.contains(s)) {
                        log.warn("ABAC violation: user={} attempted store={} outside scope={}",
                                ctx.getUserId(), s, scope);
                        throw new com.deepcommerce.platform.error.DcException(
                                com.deepcommerce.platform.error.DcErrorCode.FORBIDDEN,
                                "Access to store " + s + " is not permitted"
                        );
                    }
                }
            }
        }

        // If no store filter provided but scope is restricted, inject scope
        if (!params.containsKey("storeCode") && !ctx.getStoreScope().isEmpty()) {
            params = new java.util.HashMap<>(params);
            params.put("storeCode", ctx.getStoreScope().toArray(new String[0]));
        }
        params = enforceScopeParam(params, "sellingEntityId", ctx.getSellingEntityScope(), "selling entity");
        params = enforceScopeParam(params, "region", ctx.getRegionScope(), "region");
        params = enforceScopeParam(params, "channel", ctx.getChannelScope(), "channel");
        return params;
    }

    private Map<String, String[]> enforceScopeParam(Map<String, String[]> params, String name,
                                                     Set<String> scope, String label) {
        if (scope == null || scope.isEmpty()) return params;
        String[] requested = params.get(name);
        if (requested != null && requested.length > 0) {
            for (String value : requested) {
                if (!scope.contains(value)) {
                    log.warn("ABAC violation: user={} attempted {}={} outside scope={}",
                        UserContext.get() == null ? null : UserContext.get().getUserId(), name, value, scope);
                    throw new com.deepcommerce.platform.error.DcException(
                        com.deepcommerce.platform.error.DcErrorCode.FORBIDDEN,
                        "Access to " + label + " " + value + " is not permitted");
                }
            }
            return params;
        }
        Map<String, String[]> updated = new java.util.HashMap<>(params);
        updated.put(name, scope.toArray(new String[0]));
        return updated;
    }

    private boolean isAbacCovered(String permission) {
        if (permission == null) return false;
        return permission.startsWith("oc:order:") ||
               permission.startsWith("oc:customer:") ||
               permission.startsWith("oc:inventory:") ||
               permission.startsWith("oc:care:");
    }
}
