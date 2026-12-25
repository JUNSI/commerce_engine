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

    /**
     * True only when the verified token proves MFA/step-up authentication (acr=mfa or
     * amr/step_up containing mfa/otp). Request headers can never set this flag.
     */
    public boolean isMfaAuthenticated() {
        Object acr = claims.get("acr");
        if (acr != null && String.valueOf(acr).toLowerCase(java.util.Locale.ROOT).contains("mfa")) {
            return true;
        }
        for (String claimName : new String[]{"amr", "step_up"}) {
            Object value = claims.get(claimName);
            if (value instanceof java.util.Collection<?> collection) {
                for (Object item : collection) {
                    String normalized = item == null ? "" : String.valueOf(item).toLowerCase(java.util.Locale.ROOT);
                    if (normalized.equals("mfa") || normalized.equals("otp") || normalized.contains("mfa")) {
                        return true;
                    }
                }
            } else if (value != null) {
                String normalized = String.valueOf(value).toLowerCase(java.util.Locale.ROOT);
                if (normalized.contains("mfa") || normalized.equals("otp") || normalized.equals("true")) {
                    return true;
                }
            }
        }
        return false;
    }
}
