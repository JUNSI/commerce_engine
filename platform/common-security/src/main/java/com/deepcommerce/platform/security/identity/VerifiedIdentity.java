package com.deepcommerce.platform.security.identity;

import com.deepcommerce.platform.security.jwt.JwtVerifier;
import com.deepcommerce.platform.security.role.Role;

import java.util.Map;
import java.util.Set;

/**
 * Authenticated caller identity derived only from a verified signed token.
 * Request headers are never able to override these fields.
 */
public record VerifiedIdentity(
        String subject,
        String username,
        String tenantId,
        String kind,
        Set<String> roles,
        Set<String> scopes,
        Map<String, Object> claims
) {
    public static VerifiedIdentity fromToken(JwtVerifier.VerifiedToken token) {
        return new VerifiedIdentity(
                token.subject(),
                token.username(),
                token.tenant(),
                token.kind(),
                token.roles() == null ? Set.of() : Set.copyOf(token.roles()),
                token.scopes() == null ? Set.of() : Set.copyOf(token.scopes()),
                token.claims() == null ? Map.of() : Map.copyOf(token.claims())
        );
    }

    public boolean hasPermission(String permission) {
        if (permission == null || permission.isBlank()) {
            return false;
        }
        for (String roleKey : roles) {
            if ("SUPER_ADMIN".equalsIgnoreCase(roleKey)) {
                roleKey = "sys_admin";
            }
            Role role = Role.fromKey(roleKey);
            if (role != null && role.hasPermission(permission)) {
                return true;
            }
        }
        return false;
    }

    public String claimAsString(String name) {
        Object value = claims.get(name);
        return value == null ? null : String.valueOf(value);
    }
}
