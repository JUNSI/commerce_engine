package com.deepcommerce.platform.jwt;

import org.springframework.core.env.Environment;

import java.net.URI;
import java.util.Arrays;
import java.util.List;

/** Identity trust anchors must be explicit and protected by TLS outside isolated tests. */
public final class IdentityEndpoint {
    private IdentityEndpoint() {
    }

    public static URI requireTrustedUri(String endpoint, Environment environment) {
        return requireTrustedUri(endpoint, environment, List.of());
    }

    /** Some applications have a required runtime role in addition to the isolated test profile. */
    public static URI requireTrustedUri(String endpoint, Environment environment, List<String> testCompanionProfiles) {
        URI uri;
        try {
            uri = URI.create(endpoint);
        } catch (IllegalArgumentException e) {
            throw invalidEndpoint();
        }
        boolean loopbackTest = isolatedTest(environment, testCompanionProfiles)
                && "http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost());
        if ((!loopbackTest && !"https".equals(uri.getScheme())) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
            throw invalidEndpoint();
        }
        return uri;
    }

    public static boolean isolatedTest(Environment environment, List<String> testCompanionProfiles) {
        var profiles = Arrays.asList(environment.getActiveProfiles());
        return profiles.contains("test") && profiles.stream().allMatch(profile -> "test".equals(profile)
                || testCompanionProfiles.contains(profile));
    }

    private static IllegalArgumentException invalidEndpoint() {
        return new IllegalArgumentException("Identity trust anchor requires an explicit HTTPS URI");
    }
}
