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
    private Set<String> sellingEntityScope;
    private Set<String> regionScope;
    private Set<String> fieldScope;
    private String tenantId;
    private String maisonId;
    private String workspaceId;
    private String workspaceType;
    private boolean reviewMode;
    private String reviewModeExpiry;
    private boolean mfaAuthenticated;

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
        if (permission == null || permission.isBlank()) {
            return false;
        }
        // Composite permission expressions use '|' as OR: "oc:order:view|dc:dashboard:view".
        for (String candidate : permission.split("\\|")) {
            if (hasSinglePermission(candidate.trim())) {
                return true;
            }
        }
        return false;
    }

    private boolean hasSinglePermission(String permission) {
        if (permission.isEmpty() || roles == null) {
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

    /**
     * Group workspaces are governance-only and must never read Maison commercial data
     * or invoke commercial write endpoints.
     */
    public boolean isGroupWorkspace() {
        if (workspaceType != null && "group".equalsIgnoreCase(workspaceType.trim())) {
            return true;
        }
        if (tenantId != null && "group".equalsIgnoreCase(tenantId.trim())) {
            return true;
        }
        if (workspaceId != null) {
            String normalized = workspaceId.trim().toLowerCase();
            if (normalized.equals("group") || normalized.startsWith("group-") || normalized.startsWith("group_")) {
                return true;
            }
        }
        return false;
    }

    public String getSubjectForSessions() {
        return userId;
    }

    public boolean isMaisonWorkspace() {
        return !isGroupWorkspace();
    }
}
