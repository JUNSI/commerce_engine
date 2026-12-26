package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.ConfigItem;
import com.deepcommerce.configuration.domain.repository.ConfigItemRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Scoped configuration with deterministic inheritance and Group hard constraints
 * (P0-14). Resolution order: boutique -> channel instance -> channel type -> Maison -> Group.
 */
@Service
@RequiredArgsConstructor
public class ConfigItemService {

    private final ConfigItemRepository repository;

    public boolean isGroupTenant(String tenantId) {
        return "group".equalsIgnoreCase(tenantId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> effective(String tenantId, String maisonId,
                                               String channelType, String channelInstance, String boutiqueCode) {
        return effective(tenantId, maisonId, channelType, channelInstance, boutiqueCode, isGroupTenant(tenantId));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> effective(String tenantId, String maisonId,
                                               String channelType, String channelInstance, String boutiqueCode,
                                               boolean groupScope) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "tenantId is required");
        }
        String effectiveMaison = maisonId == null ? tenantId : maisonId;
        List<ConfigItem> all = repository.findAll();
        if (groupScope) {
            // Group workspace only exposes Group-owned hard constraints; no Maison/Channel commercial values.
            List<Map<String, Object>> result = new ArrayList<>();
            for (ConfigDefinitionRegistry.Definition definition : ConfigDefinitionRegistry.all()) {
                if (!isGroupVisible(definition)) continue;
                ConfigItem resolved = resolve(all, "group", "group", null, null, null, definition.key());
                if (resolved == null) continue;
                result.add(view(resolved, definition, "GROUP"));
            }
            result.sort(Comparator.comparing(m -> String.valueOf(m.get("key"))));
            return result;
        }
        Set<String> keys = new LinkedHashSet<>();
        for (ConfigItem item : all) {
            boolean sameTenant = tenantId.equals(item.getTenantId());
            boolean groupDefault = "GROUP".equals(item.getScopeLevel()) && "group".equals(item.getTenantId());
            if (sameTenant || groupDefault) {
                keys.add(item.getConfigKey());
            }
        }
        String requestedLevel = requestedLevel(tenantId, channelType, channelInstance, boutiqueCode);
        List<Map<String, Object>> result = new ArrayList<>();
        for (String key : keys) {
            ConfigItem resolved = resolve(all, tenantId, effectiveMaison, channelType, channelInstance, boutiqueCode, key);
            if (resolved == null) continue;
            result.add(view(resolved, ConfigDefinitionRegistry.find(key), requestedLevel));
        }
        result.sort(Comparator.comparing(m -> String.valueOf(m.get("key"))));
        return result;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> effectiveDetailed(String tenantId, String maisonId,
                                                       String channelType, String channelInstance, String boutiqueCode) {
        return effectiveDetailed(tenantId, maisonId, channelType, channelInstance, boutiqueCode, isGroupTenant(tenantId));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> effectiveDetailed(String tenantId, String maisonId,
                                                       String channelType, String channelInstance, String boutiqueCode,
                                                       boolean groupScope) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "tenantId is required");
        }
        String effectiveMaison = maisonId == null ? tenantId : maisonId;
        List<ConfigItem> all = repository.findAll();
        String requestedLevel = groupScope ? "GROUP" : requestedLevel(tenantId, channelType, channelInstance, boutiqueCode);
        List<Map<String, Object>> result = new ArrayList<>();
        for (ConfigDefinitionRegistry.Definition definition : ConfigDefinitionRegistry.all()) {
            if (groupScope && !isGroupVisible(definition)) {
                continue;
            }
            ConfigItem resolved = definition.externalReadOnly() ? null
                : groupScope
                    ? resolve(all, "group", "group", null, null, null, definition.key())
                    : resolve(all, tenantId, effectiveMaison, channelType, channelInstance, boutiqueCode, definition.key());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", definition.key());
            row.put("definitionOwner", definition.ownerLevel());
            row.put("type", definition.type());
            row.put("description", definition.description());
            row.put("externalReadOnly", definition.externalReadOnly());
            row.put("hardConstraint", definition.groupHardConstraint());
            row.put("allowedValues", definition.allowedValues());
            row.put("min", definition.min());
            row.put("max", definition.max());
            row.put("defaultValue", definition.defaultValue());
            if (definition.externalReadOnly()) {
                row.put("value", null);
                row.put("source", "EXTERNAL_MASTER_DATA");
                row.put("scope", "EXTERNAL");
                row.put("locked", true);
                row.put("version", null);
                row.put("updatedAt", null);
                row.put("status", "EXTERNAL_READONLY");
                row.put("resolution", "EXTERNAL_READONLY");
                row.put("inherited", false);
            } else if (resolved != null) {
                Map<String, Object> resolvedView = view(resolved, definition, requestedLevel);
                row.putAll(resolvedView);
            } else {
                row.put("value", null);
                row.put("source", "UNSET");
                row.put("scope", "UNSET");
                row.put("locked", definition.groupHardConstraint());
                row.put("version", null);
                row.put("updatedAt", null);
                row.put("status", "MISSING");
                row.put("resolution", "MISSING");
                row.put("inherited", false);
            }
            result.add(row);
        }
        return result;
    }

    private Map<String, Object> view(ConfigItem resolved, ConfigDefinitionRegistry.Definition definition,
                                     String requestedLevel) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("key", resolved.getConfigKey());
        row.put("value", resolved.getConfigValue());
        row.put("source", resolved.getSource());
        row.put("scope", resolved.getScopeLevel());
        row.put("locked", Boolean.TRUE.equals(resolved.getLocked()));
        row.put("version", resolved.getVersion());
        row.put("updatedAt", resolved.getUpdatedAt());
        String resolution = ConfigDefinitionRegistry.resolution(definition, resolved, requestedLevel);
        row.put("status", resolution);
        row.put("resolution", resolution);
        row.put("inherited", "INHERITED".equals(resolution) || "LOCKED".equals(resolution));
        if (definition != null) {
            row.put("definitionOwner", definition.ownerLevel());
            row.put("type", definition.type());
            row.put("externalReadOnly", definition.externalReadOnly());
            row.put("hardConstraint", definition.groupHardConstraint());
            row.put("ownedByCurrentScope", Objects.equals(definition.ownerLevel(), resolved.getScopeLevel()));
        }
        return row;
    }

    private String requestedLevel(String tenantId, String channelType, String channelInstance, String boutiqueCode) {
        if (isBlank(boutiqueCode) == false) return "BOUTIQUE";
        if (isBlank(channelInstance) == false || isBlank(channelType) == false) return "CHANNEL";
        if ("group".equalsIgnoreCase(tenantId)) return "GROUP";
        return "MAISON";
    }

    private ConfigItem resolve(List<ConfigItem> all, String tenantId, String maisonId,
                               String channelType, String channelInstance, String boutiqueCode, String key) {
        if (boutiqueCode != null && !boutiqueCode.isBlank()) {
            ConfigItem item = find(all, key, "BOUTIQUE", tenantId, maisonId, channelType, channelInstance, boutiqueCode);
            if (item != null) return item;
        }
        if (channelInstance != null && !channelInstance.isBlank()) {
            ConfigItem item = find(all, key, "CHANNEL", tenantId, maisonId, channelType, channelInstance, null);
            if (item != null) return item;
        }
        if (channelType != null && !channelType.isBlank()) {
            ConfigItem item = find(all, key, "CHANNEL", tenantId, maisonId, channelType, null, null);
            if (item != null) return item;
        }
        ConfigItem maison = find(all, key, "MAISON", tenantId, maisonId, null, null, null);
        if (maison != null) return maison;
        return find(all, key, "GROUP", "group", null, null, null, null);
    }

    private ConfigItem find(List<ConfigItem> all, String key, String scopeLevel, String tenantId, String maisonId,
                            String channelType, String channelInstance, String boutiqueCode) {
        for (ConfigItem item : all) {
            if (!key.equals(item.getConfigKey()) || !scopeLevel.equals(item.getScopeLevel())) continue;
            if (!Objects.equals(tenantId, item.getTenantId())) continue;
            if (!Objects.equals(emptyToNull(maisonId), emptyToNull(item.getMaisonId()))) continue;
            if (!Objects.equals(emptyToNull(channelType), emptyToNull(item.getChannelType()))) continue;
            if (!Objects.equals(emptyToNull(channelInstance), emptyToNull(item.getChannelInstance()))) continue;
            if (!Objects.equals(emptyToNull(boutiqueCode), emptyToNull(item.getBoutiqueCode()))) continue;
            return item;
        }
        return null;
    }

    @Transactional
    public ConfigItem save(ConfigItem candidate) {
        if (candidate == null || candidate.getConfigKey() == null || candidate.getConfigKey().isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "configKey is required");
        }
        if (candidate.getConfigValue() == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "configValue is required");
        }
        String scope = candidate.getScopeLevel();
        if (scope == null || scope.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "scopeLevel is required");
        }
        scope = scope.toUpperCase(Locale.ROOT);
        candidate.setScopeLevel(scope);
        candidate.setConfigKey(candidate.getConfigKey().trim());
        candidate.setConfigValue(candidate.getConfigValue().trim());
        ConfigDefinitionRegistry.Definition definition = ConfigDefinitionRegistry.require(candidate.getConfigKey());
        ConfigDefinitionRegistry.enforceScopeOwnership(definition, scope);
        ConfigDefinitionRegistry.validateValue(definition, candidate.getConfigValue());

        if ("GROUP".equals(scope)) {
            String key = candidate.getConfigKey();
            boolean technicalAllowed = key.startsWith("security.") || key.startsWith("platform.")
                || key.equals("payment.allowed_methods") || key.equals("discount.max_rate");
            if (!technicalAllowed || !"GROUP".equals(definition.ownerLevel())) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Group may only define technical, security or resource boundary constraints");
            }
            candidate.setTenantId("group");
            candidate.setMaisonId(null);
            candidate.setMarketId(null);
            candidate.setChannelType(null);
            candidate.setChannelInstance(null);
            candidate.setBoutiqueCode(null);
        } else if (candidate.getTenantId() == null || candidate.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "tenantId is required");
        }

        List<ConfigItem> all = repository.findAll();
        ConfigItem groupItem = find(all, candidate.getConfigKey(), "GROUP", "group", null, null, null, null);
        ConfigItem maisonItem = find(all, candidate.getConfigKey(), "MAISON", candidate.getTenantId(),
            emptyToNull(candidate.getMaisonId()) == null ? candidate.getTenantId() : candidate.getMaisonId(),
            null, null, null);

        if (!"GROUP".equals(scope) && groupItem != null && Boolean.TRUE.equals(groupItem.getLocked())
            && !"payment.allowed_methods".equals(candidate.getConfigKey())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group constraint is locked and cannot be overridden: " + candidate.getConfigKey());
        }
        ConfigDefinitionRegistry.enforceParentConstraints(definition, candidate, groupItem, maisonItem);
        if (!"GROUP".equals(scope) && Boolean.TRUE.equals(candidate.getLocked())
            && (maisonItem == null || !Boolean.TRUE.equals(maisonItem.getLocked()))) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Only Group or existing owner locks can lock configuration: " + candidate.getConfigKey());
        }

        ConfigItem existing = find(all, candidate.getConfigKey(), scope, candidate.getTenantId(),
            candidate.getMaisonId(), candidate.getChannelType(), candidate.getChannelInstance(), candidate.getBoutiqueCode());
        ConfigItem target = existing == null ? new ConfigItem() : existing;
        target.setScopeLevel(scope);
        target.setTenantId(candidate.getTenantId());
        target.setMaisonId(emptyToNull(candidate.getMaisonId()));
        target.setMarketId(emptyToNull(candidate.getMarketId()));
        target.setChannelType(emptyToNull(candidate.getChannelType()));
        target.setChannelInstance(emptyToNull(candidate.getChannelInstance()));
        target.setBoutiqueCode(emptyToNull(candidate.getBoutiqueCode()));
        target.setConfigKey(candidate.getConfigKey());
        target.setConfigValue(candidate.getConfigValue());
        target.setLocked(existing != null ? Boolean.TRUE.equals(existing.getLocked())
            : "GROUP".equals(scope) && Boolean.TRUE.equals(candidate.getLocked()));
        target.setSource(scope + ("GROUP".equals(scope) ? "" : "_GOVERNED"));
        target.setVersion(existing == null ? 1 : (existing.getVersion() == null ? 2 : existing.getVersion() + 1));
        return repository.save(target);
    }

    @Transactional
    public void seedDefaultConfig() {
        seed("GROUP", "group", null, null, null, null, "security.require_mfa", "true", true, "GROUP");
        seed("GROUP", "group", null, null, null, null, "payment.allowed_methods", "ALIPAY,WECHAT_PAY,UNIONPAY", true, "GROUP");
        seed("GROUP", "group", null, null, null, null, "platform.data_isolation", "tenant-enforced", true, "GROUP");
        seed("GROUP", "group", null, null, null, null, "discount.max_rate", "0.20", true, "GROUP");
        for (String maison : List.of("maison-a", "maison-b")) {
            seed("MAISON", maison, maison, null, null, null, "discount.gold", "0.10", false, "MAISON");
            seed("MAISON", maison, maison, null, null, null, "discount.platinum", "0.15", false, "MAISON");
            seed("MAISON", maison, maison, null, null, null, "payment.max_amount", "100000", false, "MAISON");
            seed("MAISON", maison, maison, null, null, null, "payment.currency", "CNY", true, "MAISON");
            seed("CHANNEL", maison, maison, "web", null, null, "payment.enabled", "true", false, "CHANNEL");
            seed("CHANNEL", maison, maison, "crc", null, null, "payment.enabled", "true", false, "CHANNEL");
            seed("CHANNEL", maison, maison, "retail", null, null, "payment.enabled", "false", true, "CHANNEL");
            seed("CHANNEL", maison, maison, "retail", null, null, "discount.enabled", "false", false, "CHANNEL");
        }
    }

    private void seed(String scope, String tenant, String maison, String channelType, String channelInstance,
                      String boutique, String key, String value, boolean locked, String source) {
        ConfigItem probe = new ConfigItem();
        probe.setTenantId(tenant);
        probe.setMaisonId(maison);
        probe.setChannelType(channelType);
        probe.setChannelInstance(channelInstance);
        probe.setBoutiqueCode(boutique);
        probe.setConfigKey(key);
        if (find(repository.findAll(), key, scope, tenant, maison, channelType, channelInstance, boutique) != null) {
            return;
        }
        probe.setScopeLevel(scope);
        probe.setConfigValue(value);
        probe.setLocked(locked);
        probe.setSource(source);
        probe.setVersion(1);
        repository.save(probe);
    }

    public Map<String, String> groupConstraintValues() {
        Map<String, String> values = new LinkedHashMap<>();
        for (ConfigItem item : repository.findAll()) {
            if ("GROUP".equals(item.getScopeLevel())) {
                values.put(item.getConfigKey(), item.getConfigValue());
            }
        }
        return values;
    }

    /**
     * Group workspace visibility: only Group-owned hard/technical constraints. Maison and
     * Channel commercial definitions and external master-data definitions are excluded.
     */
    private boolean isGroupVisible(ConfigDefinitionRegistry.Definition definition) {
        if (definition == null || definition.externalReadOnly()) return false;
        String owner = definition.ownerLevel();
        return "GROUP".equalsIgnoreCase(owner) || definition.groupHardConstraint();
    }

    public static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
