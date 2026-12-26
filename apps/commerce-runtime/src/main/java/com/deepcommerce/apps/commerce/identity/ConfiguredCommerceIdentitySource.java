package com.deepcommerce.apps.commerce.identity;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class ConfiguredCommerceIdentitySource implements CommerceIdentitySource {

    private final Set<String> revokedTokens = ConcurrentHashMap.newKeySet();

    @Override
    public Optional<String> resolveTenant(String issuer, String subject) {
        if (issuer == null || issuer.isBlank()) {
            return Optional.empty();
        }
        String candidate = issuer;
        int scheme = candidate.indexOf("://");
        if (scheme >= 0) {
            candidate = candidate.substring(scheme + 3);
        }
        int slash = candidate.indexOf('/');
        String tenant = slash > 0 ? candidate.substring(0, slash) : candidate;
        return tenant.isBlank() ? Optional.empty() : Optional.of(tenant);
    }

    @Override
    public boolean isTokenActive(String jti) {
        return jti == null || !revokedTokens.contains(jti);
    }

    public void revoke(String jti) {
        if (jti != null && !jti.isBlank()) {
            revokedTokens.add(jti);
        }
    }

    public void clearRevocations() {
        revokedTokens.clear();
    }
}
