package com.deepcommerce.platform.jwt;

import org.springframework.core.env.Environment;

import java.net.URI;

/** Identity trust anchors must be explicit and protected by TLS outside isolated tests. */
public final class IdentityEndpoint {
    private IdentityEndpoint() {
    }

    public static URI requireTrustedUri(String endpoint, Environment environment) {
        URI uri;
        try {
            uri = URI.create(endpoint);
        } catch (IllegalArgumentException e) {
            throw invalidEndpoint();
        }
        String[] profiles = environment.getActiveProfiles();
        boolean loopbackTest = profiles.length == 1 && "test".equals(profiles[0])
                && "http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost());
        if ((!loopbackTest && !"https".equals(uri.getScheme())) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
            throw invalidEndpoint();
        }
        return uri;
    }

    private static IllegalArgumentException invalidEndpoint() {
        return new IllegalArgumentException("Identity trust anchor requires an explicit HTTPS URI");
    }
}
