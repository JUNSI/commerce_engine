package com.deepcommerce.apps.integration.connector;

import java.util.Set;

/**
 * Request-scoped authenticated identity populated by the Integration Runtime permission
 * interceptor. Domain services use it for audit actor attribution only; authorization
 * is enforced by the interceptor before controller invocation.
 */
public final class IntegrationRequestContext {

    public record Identity(String userId, String username, Set<String> roles, String workspaceId) {
        public String actor() {
            if (username != null && !username.isBlank()) return username;
            return userId;
        }
    }

    private static final ThreadLocal<Identity> CURRENT = new ThreadLocal<>();

    private IntegrationRequestContext() {
    }

    static void set(Identity identity) {
        CURRENT.set(identity);
    }

    public static Identity get() {
        return CURRENT.get();
    }

    public static String getActor() {
        Identity identity = CURRENT.get();
        return identity == null ? null : identity.actor();
    }

    public static String getWorkspaceId() {
        Identity identity = CURRENT.get();
        return identity == null ? null : identity.workspaceId();
    }

    static void clear() {
        CURRENT.remove();
    }
}
