package com.deepcommerce.apps.commerce.identity;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class ConfiguredCommerceIdentitySource implements CommerceIdentitySource {

    private final ConcurrentHashMap<String, Boolean> tokenStatus = new ConcurrentHashMap<>();

    @Override
    public Optional<String> resolveTenant(String issuer, String subject) {
        return Optional.ofNullable(issuer).map(i -> i.split("/")[0]);
    }

    @Override
    public boolean isTokenActive(String jti) {
        return jti == null || tokenStatus.getOrDefault(jti, true);
    }
}
