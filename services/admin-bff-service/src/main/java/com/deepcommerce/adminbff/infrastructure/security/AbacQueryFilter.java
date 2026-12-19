package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.ScopeIdentifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.HashMap;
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
        if (permissionPrefix == null || permissionPrefix.isBlank()) throw denied();
        if (!isAbacCovered(permissionPrefix)) {
            return params;
        }
        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getUserId() == null || ctx.getUserId().isBlank()) {
            throw denied();
        }
        Set<String> scope = ctx.getStoreScope();
        if (scope == null || scope.isEmpty() || scope.stream().anyMatch(store -> !ScopeIdentifier.isExact(store))) {
            throw denied();
        }
        String[] stores = scope.toArray(String[]::new);
        if (params.containsKey("storeCode")) {
            String[] requested = params.get("storeCode");
            if (requested == null || requested.length == 0) throw denied();
            stores = requested.clone();
            for (String store : stores) {
                if (store == null || !scope.contains(store)) throw denied();
            }
        }
        var scoped = new HashMap<>(params);
        scoped.put("storeCode", stores);
        return scoped;
    }

    private static DcException denied() {
        log.warn("ABAC denied: missing or unauthorized store scope");
        return new DcException(DcErrorCode.FORBIDDEN, "Store access denied");
    }

    private boolean isAbacCovered(String permission) {
        return permission.startsWith("oc:order:") ||
               permission.startsWith("oc:customer:") ||
               permission.startsWith("oc:inventory:") ||
               permission.startsWith("oc:care:");
    }
}
