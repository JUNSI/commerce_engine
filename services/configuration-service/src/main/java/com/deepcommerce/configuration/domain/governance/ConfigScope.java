package com.deepcommerce.configuration.domain.governance;

import com.deepcommerce.platform.ownership.ScopeIdentifier;

/** A channel instance and a store are separate dimensions, never substitutes for a Maison. */
public record ConfigScope(String tenant, String maison, String channel, String instance, String store) {
    public enum Level { MAISON, CHANNEL, INSTANCE, STORE }

    public ConfigScope {
        if (!ScopeIdentifier.isTenant(tenant) || !ScopeIdentifier.isExact(maison)) {
            throw new IllegalArgumentException("An exact tenant and Maison are required");
        }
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

    static boolean isExact(String id) {
        return id != null && !id.isBlank() && id.equals(id.strip()) && !id.contains("*")
                && id.codePoints().noneMatch(cp -> Character.isISOControl(cp)
                        || Character.getType(cp) == Character.SURROGATE);
    }

    static void exact(String id) {
        if (!isExact(id)) throw new IllegalArgumentException("An exact identifier is required");
    }
}
