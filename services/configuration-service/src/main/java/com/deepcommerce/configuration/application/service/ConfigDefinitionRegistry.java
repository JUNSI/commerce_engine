package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.ConfigItem;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Typed configuration definitions, owner hierarchy, read-only external master data and
 * Group hard-constraint enforcement (P0-14).
 */
public final class ConfigDefinitionRegistry {

    public record Definition(
        String key,
        String ownerLevel,
        String type,
        String description,
        boolean externalReadOnly,
        boolean groupHardConstraint,
        boolean maisonMutable,
        boolean channelMutable,
        String allowedValues,
        BigDecimal min,
        BigDecimal max,
        String defaultValue
    ) {}

    private static final Map<String, Definition> DEFINITIONS = new LinkedHashMap<>();
    private static final Set<String> DISABLED_VALUES = Set.of("false", "off", "disabled", "0", "none");

    static {
        register(new Definition("security.require_mfa", "GROUP", "BOOLEAN",
            "Group security hard constraint: MFA is required", false, true, false, false,
            "true,false", null, null, "true"));
        register(new Definition("payment.allowed_methods", "GROUP", "CSV",
            "Group hard constraint: allowed payment methods; Maison may narrow but never add", false, true, true, true,
            "ALIPAY,WECHAT_PAY,UNIONPAY", null, null, "ALIPAY,WECHAT_PAY,UNIONPAY"));
        register(new Definition("platform.data_isolation", "GROUP", "STRING",
            "Group hard constraint: tenant isolation mode", false, true, false, false,
            "tenant-enforced", null, null, "tenant-enforced"));
        register(new Definition("discount.max_rate", "GROUP", "DECIMAL",
            "Group hard constraint: maximum discount rate", false, true, false, false,
            null, BigDecimal.ZERO, new BigDecimal("0.20"), "0.20"));
        register(new Definition("discount.gold", "MAISON", "DECIMAL",
            "Maison default gold discount rate", false, false, true, true,
            null, BigDecimal.ZERO, new BigDecimal("0.20"), "0.10"));
        register(new Definition("discount.platinum", "MAISON", "DECIMAL",
            "Maison default platinum discount rate", false, false, true, true,
            null, BigDecimal.ZERO, new BigDecimal("0.20"), "0.15"));
        register(new Definition("payment.max_amount", "MAISON", "DECIMAL",
            "Maison default payment maximum amount", false, false, true, true,
            null, BigDecimal.ZERO, new BigDecimal("100000"), "100000"));
        register(new Definition("payment.currency", "MAISON", "STRING",
            "Maison payment currency", false, false, true, true,
            "CNY,USD,EUR,HKD", null, null, "CNY"));
        register(new Definition("payment.enabled", "CHANNEL", "BOOLEAN",
            "Channel payment enablement", false, false, false, true,
            "true,false", null, null, "true"));
        register(new Definition("discount.enabled", "CHANNEL", "BOOLEAN",
            "Channel discount enablement", false, false, false, true,
            "true,false", null, null, "false"));
        register(new Definition("master.store.registry", "EXTERNAL", "EXTERNAL",
            "External master data: store registry (read-only)", true, false, false, false,
            null, null, null, null));
        register(new Definition("master.product.catalog", "EXTERNAL", "EXTERNAL",
            "External master data: product catalog (read-only)", true, false, false, false,
            null, null, null, null));
        register(new Definition("master.customer.identity", "EXTERNAL", "EXTERNAL",
            "External master data: customer identity (read-only)", true, false, false, false,
            null, null, null, null));
        register(new Definition("external.sap.legal_entity", "EXTERNAL", "EXTERNAL",
            "External master data: SAP legal entity (read-only)", true, false, false, false,
            null, null, null, null));
    }

    private ConfigDefinitionRegistry() {}

    private static void register(Definition definition) {
        DEFINITIONS.put(definition.key(), definition);
    }

    public static List<Definition> all() {
        return List.copyOf(DEFINITIONS.values());
    }

    public static Definition find(String key) {
        return key == null ? null : DEFINITIONS.get(key);
    }

    public static Definition require(String key) {
        Definition definition = find(key);
        if (definition == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Unknown configuration key; only registered definitions are writable: " + key);
        }
        if (definition.externalReadOnly()) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "External master data is read-only in CE: " + key);
        }
        return definition;
    }

    public static void validateValue(Definition definition, String value) {
        if (value == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "configValue is required");
        }
        String trimmed = value.trim();
        switch (definition.type()) {
            case "BOOLEAN" -> {
                if (!List.of("true", "false").contains(trimmed.toLowerCase(Locale.ROOT))) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        definition.key() + " must be true or false");
                }
            }
            case "DECIMAL" -> {
                BigDecimal number;
                try {
                    number = new BigDecimal(trimmed);
                } catch (NumberFormatException e) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST, definition.key() + " must be a decimal");
                }
                if (definition.min() != null && number.compareTo(definition.min()) < 0) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        definition.key() + " must be >= " + definition.min());
                }
                if (definition.max() != null && number.compareTo(definition.max()) > 0) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        definition.key() + " must be <= " + definition.max());
                }
            }
            case "CSV", "STRING" -> {
                if (definition.allowedValues() == null || definition.allowedValues().isBlank()) break;
                Set<String> allowed = new LinkedHashSet<>(Arrays.asList(definition.allowedValues().split(",")));
                List<String> tokens = "CSV".equals(definition.type())
                    ? Arrays.stream(trimmed.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList()
                    : List.of(trimmed);
                if (tokens.isEmpty()) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST, definition.key() + " must not be empty");
                }
                for (String token : tokens) {
                    if (!allowed.contains(token)) {
                        throw new DcException(DcErrorCode.INVALID_REQUEST,
                            definition.key() + " contains unsupported value: " + token + " (allowed: " + allowed + ")");
                    }
                }
            }
            default -> { /* EXTERNAL handled earlier */ }
        }
    }

    public static void enforceScopeOwnership(Definition definition, String scope) {
        String owner = definition.ownerLevel();
        String normalized = scope == null ? "" : scope.toUpperCase(Locale.ROOT);
        switch (owner) {
            case "GROUP" -> {
                if (!"GROUP".equals(normalized) && !definition.maisonMutable() && !definition.channelMutable()) {
                    throw new DcException(DcErrorCode.FORBIDDEN,
                        "Group hard constraint cannot be overridden: " + definition.key());
                }
                if ("GROUP".equals(normalized) && !"GROUP".equals(owner)) {
                    throw new DcException(DcErrorCode.FORBIDDEN,
                        "Group workspace cannot set commercial Maison configuration: " + definition.key());
                }
            }
            case "MAISON" -> {
                if ("GROUP".equals(normalized)) {
                    throw new DcException(DcErrorCode.FORBIDDEN,
                        "Group workspace cannot set commercial Maison configuration: " + definition.key());
                }
                if ("BOUTIQUE".equals(normalized) && !definition.channelMutable()) {
                    throw new DcException(DcErrorCode.FORBIDDEN,
                        "Configuration key is not mutable at boutique scope: " + definition.key());
                }
            }
            case "CHANNEL" -> {
                if (!"CHANNEL".equals(normalized) && !"BOUTIQUE".equals(normalized)) {
                    throw new DcException(DcErrorCode.FORBIDDEN,
                        "Channel configuration must be set at CHANNEL scope: " + definition.key());
                }
            }
            default -> throw new DcException(DcErrorCode.FORBIDDEN,
                "External master data is read-only in CE: " + definition.key());
        }
    }

    public static void enforceParentConstraints(Definition definition, ConfigItem candidate,
                                                ConfigItem groupItem, ConfigItem maisonItem) {
        if ("GROUP".equals(candidate.getScopeLevel())) {
            return;
        }
        if (groupItem != null && candidate.getConfigKey().equals("security.require_mfa")
            && !"true".equalsIgnoreCase(candidate.getConfigValue())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group hard constraint cannot be relaxed: security.require_mfa must remain true");
        }
        if (groupItem != null && candidate.getConfigKey().equals("platform.data_isolation")
            && !groupItem.getConfigValue().equalsIgnoreCase(candidate.getConfigValue())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group hard constraint cannot be changed at lower scope: platform.data_isolation");
        }
        if (candidate.getConfigKey().equals("payment.allowed_methods")) {
            Set<String> parentAllowed = new LinkedHashSet<>();
            if (groupItem != null) {
                for (String part : groupItem.getConfigValue().split(",")) {
                    if (!part.isBlank()) parentAllowed.add(part.trim());
                }
            } else {
                for (String part : definition.defaultValue().split(",")) parentAllowed.add(part.trim());
            }
            for (String part : candidate.getConfigValue().split(",")) {
                String token = part.trim();
                if (!token.isEmpty() && !parentAllowed.contains(token)) {
                    throw new DcException(DcErrorCode.FORBIDDEN,
                        "Maison cannot relax Group hard constraint payment.allowed_methods: " + token);
                }
            }
        }
        if (List.of("discount.gold", "discount.platinum", "discount.max_rate", "payment.max_amount")
            .contains(candidate.getConfigKey())) {
            BigDecimal value;
            BigDecimal parentLimit;
            try {
                value = new BigDecimal(candidate.getConfigValue());
            } catch (NumberFormatException e) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Decimal value required for " + candidate.getConfigKey());
            }
            if (candidate.getConfigKey().equals("discount.gold") || candidate.getConfigKey().equals("discount.platinum")) {
                parentLimit = groupItem != null ? new BigDecimal(groupItem.getConfigValue()) : new BigDecimal("0.20");
            } else if (candidate.getConfigKey().equals("discount.max_rate")) {
                parentLimit = groupItem != null ? new BigDecimal(groupItem.getConfigValue()) : new BigDecimal("0.20");
            } else {
                parentLimit = new BigDecimal("100000");
            }
            if (value.compareTo(parentLimit) > 0) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Group hard constraint exceeded for " + candidate.getConfigKey() + ": " + value + " > " + parentLimit);
            }
        }
        if (maisonItem != null && Boolean.TRUE.equals(maisonItem.getLocked())
            && ("CHANNEL".equals(candidate.getScopeLevel()) || "BOUTIQUE".equals(candidate.getScopeLevel()))) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Maison value is locked and cannot be overridden: " + candidate.getConfigKey());
        }
    }

    public static String resolution(Definition definition, ConfigItem resolved, String requestedLevel) {
        if (definition.externalReadOnly()) {
            return "EXTERNAL_READONLY";
        }
        if (resolved == null) {
            return "MISSING";
        }
        if (!"GROUP".equals(resolved.getScopeLevel()) && requestedLevel != null
            && Boolean.TRUE.equals(resolved.getLocked()) && !resolved.getScopeLevel().equals(requestedLevel)) {
            return "LOCKED";
        }
        if ("GROUP".equals(resolved.getScopeLevel()) && !"GROUP".equals(requestedLevel)
            && Boolean.TRUE.equals(resolved.getLocked())) {
            return "LOCKED";
        }
        if (resolved.getConfigValue() != null
            && DISABLED_VALUES.contains(resolved.getConfigValue().trim().toLowerCase(Locale.ROOT))) {
            return "DISABLED";
        }
        if (requestedLevel != null && !requestedLevel.equals(resolved.getScopeLevel())) {
            return "INHERITED";
        }
        return "SET";
    }

    public static Set<String> parseCsv(String value) {
        Set<String> tokens = new LinkedHashSet<>();
        if (value == null) return tokens;
        for (String part : value.split(",")) {
            if (!part.isBlank()) tokens.add(part.trim());
        }
        return tokens;
    }
}
