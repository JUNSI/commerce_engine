package com.deepcommerce.apps.integration.connector;

import java.util.Locale;

/**
 * Supported OMS provider profiles. New providers can be added as additional profiles without
 * branching on connector IDs; instance.mappingProfile / instance.provider take precedence and
 * connector ID is used only as a backward-compatible fallback for seed data.
 */
public enum OmsProviderProfile {
    BAISON("BAISON", "BAISON_V1", "/api/inventory/stock", false),
    BAOZUN("BAOZUN", "BAOZUN_V1", "/api/inventory/query", true),
    GENERIC("GENERIC", "GENERIC_V1", "/api/inventory/stock", false);

    private final String code;
    private final String mappingVersion;
    private final String inventoryPath;
    private final boolean baozunShape;

    OmsProviderProfile(String code, String mappingVersion, String inventoryPath, boolean baozunShape) {
        this.code = code;
        this.mappingVersion = mappingVersion;
        this.inventoryPath = inventoryPath;
        this.baozunShape = baozunShape;
    }

    public String code() {
        return code;
    }

    public String mappingVersion() {
        return mappingVersion;
    }

    public String inventoryPath() {
        return inventoryPath;
    }

    public boolean baozunShape() {
        return baozunShape;
    }

    public static OmsProviderProfile fromCode(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (normalized.endsWith("_V1")) normalized = normalized.substring(0, normalized.length() - 3);
        for (OmsProviderProfile profile : values()) {
            if (profile.code.equals(normalized) || profile.mappingVersion.equalsIgnoreCase(raw.trim())) {
                return profile;
            }
        }
        return null;
    }

    public static OmsProviderProfile resolve(Connector connector, ConnectorInstance instance) {
        if (instance != null) {
            OmsProviderProfile fromMapping = fromCode(instance.getMappingProfile());
            if (fromMapping != null) return fromMapping;
            OmsProviderProfile fromProvider = fromCode(instance.getProvider());
            if (fromProvider != null) return fromProvider;
        }
        String id = connector == null ? null : connector.getId();
        String name = connector == null ? null : connector.getName();
        String combined = (id == null ? "" : id) + " " + (name == null ? "" : name);
        if (combined.toLowerCase(Locale.ROOT).contains("baozun")) return BAOZUN;
        return BAISON;
    }

    public static OmsProviderProfile resolveById(String connectorId) {
        if (connectorId != null && connectorId.toLowerCase(Locale.ROOT).contains("baozun")) {
            return BAOZUN;
        }
        return BAISON;
    }
}
