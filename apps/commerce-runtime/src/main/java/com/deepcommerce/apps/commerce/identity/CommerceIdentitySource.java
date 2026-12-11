package com.deepcommerce.apps.commerce.identity;

import java.util.Optional;

public interface CommerceIdentitySource {
    Optional<String> resolveTenant(String issuer, String subject);
    boolean isTokenActive(String jti);
}
