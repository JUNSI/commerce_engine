package com.deepcommerce.adminbff.infrastructure.security;

import lombok.Builder;
import lombok.Data;

import java.util.Set;

/**
 * Request-scoped user context populated from a verified JWT (or, when explicitly enabled,
 * trusted gateway headers in a private deployment).
 */
@Data
@Builder
public class UserContext {
    private String userId;
    private String username;
    private Set<String> roles;
    private Set<String> scopes;
    private Set<String> storeScope;
    private Set<String> channelScope;
    private Set<String> brandScope;
    private String tenantId;
    private String maisonId;
    private boolean reviewMode;
    private String reviewModeExpiry;

    private static final ThreadLocal<UserContext> CURRENT = new ThreadLocal<>();

    public static void set(UserContext ctx) {
        CURRENT.set(ctx);
    }

    public static UserContext get() {
        return CURRENT.get();
    }

    public static void clear() {
        CURRENT.remove();
    }

    public boolean hasRole(String role) {
        return roles != null && roles.stream().anyMatch(r -> r.equalsIgnoreCase(role));
    }

    public boolean hasAnyRole(Set<String> required) {
        if (roles == null) return false;
        return roles.stream().map(String::toLowerCase)
                .anyMatch(r -> required.stream().map(String::toLowerCase).toList().contains(r));
    }

    public boolean hasScope(String scope) {
        return scopes != null && scopes.contains(scope);
    }

    public boolean hasPermission(String permission) {
        if (roles == null) {
            return false;
        }
        for (String roleKey : roles) {
            var role = com.deepcommerce.platform.security.role.Role.fromKey(roleKey);
            if (role != null && role.hasPermission(permission)) {
                return true;
            }
        }
        return false;
    }
}
