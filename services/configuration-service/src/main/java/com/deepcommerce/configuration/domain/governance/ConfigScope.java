package com.deepcommerce.configuration.domain.governance;

/** A channel instance and a store are separate dimensions, never substitutes for a Maison. */
public record ConfigScope(String tenant, String maison, String channel, String instance, String store) {
    public enum Level { MAISON, CHANNEL, INSTANCE, STORE }

    public ConfigScope {
        workspaceId(tenant);
        workspaceId(maison);
        if (channel != null) exact(channel);
        if (instance != null) exact(instance);
        if (store != null) exact(store);
        if ((instance != null && channel == null) || (store != null && channel != null)) {
            throw new IllegalArgumentException("Use a distinct channel or store scope");
        }
    }

    public Level level() {
        if (store != null) return Level.STORE;
        if (instance != null) return Level.INSTANCE;
        return channel == null ? Level.MAISON : Level.CHANNEL;
    }

    public ConfigScope parent() {
        return switch (level()) {
            case MAISON -> null;
            case INSTANCE -> new ConfigScope(tenant, maison, channel, null, null);
            case CHANNEL, STORE -> new ConfigScope(tenant, maison, null, null, null);
        };
    }

    // Match TransactionScope.TenantId and MaisonId without limiting unrelated catalog values.
    private static void workspaceId(String id) {
        exact(id);
        if (id.codePointCount(0, id.length()) > 64) {
            throw new IllegalArgumentException("Tenant and Maison identifiers cannot exceed 64 code points");
        }
    }

    static void exact(String id) {
        if (id == null || id.isBlank() || !id.equals(id.strip()) || id.contains("*")
                || id.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("An exact identifier is required");
        }
    }
}
