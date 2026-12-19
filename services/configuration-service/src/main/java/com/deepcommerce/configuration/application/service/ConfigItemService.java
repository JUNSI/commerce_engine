package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.ConfigItem;
import com.deepcommerce.configuration.domain.repository.ConfigItemRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Scoped configuration with inheritance and group hard constraints.
 * Resolution order: boutique -> channel instance -> channel type -> Maison -> Group.
 */
@Service
@RequiredArgsConstructor
public class ConfigItemService {

    private final ConfigItemRepository repository;

    @Transactional(readOnly = true)
    public List<Map<String, Object>> effective(String tenantId, String maisonId,
                                               String channelType, String channelInstance, String boutiqueCode) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "tenantId is required");
        }
        String effectiveMaison = maisonId == null ? tenantId : maisonId;
        List<ConfigItem> all = repository.findAll();
        Set<String> keys = new LinkedHashSet<>();
        for (ConfigItem item : all) {
            boolean sameTenant = tenantId.equals(item.getTenantId());
            boolean groupDefault = "GROUP".equals(item.getScopeLevel()) && "group".equals(item.getTenantId());
            if (sameTenant || groupDefault) {
                keys.add(item.getConfigKey());
            }
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (String key : keys) {
            ConfigItem resolved = resolve(all, tenantId, effectiveMaison, channelType, channelInstance, boutiqueCode, key);
            if (resolved == null) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", resolved.getConfigKey());
            row.put("value", resolved.getConfigValue());
            row.put("source", resolved.getSource());
            row.put("scope", resolved.getScopeLevel());
            row.put("locked", Boolean.TRUE.equals(resolved.getLocked()));
            row.put("version", resolved.getVersion());
            row.put("updatedAt", resolved.getUpdatedAt());
            result.add(row);
        }
        result.sort(Comparator.comparing(m -> String.valueOf(m.get("key"))));
        return result;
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
        scope = scope.toUpperCase();
        candidate.setScopeLevel(scope);
        if ("GROUP".equals(scope)) {
            String key = candidate.getConfigKey();
            boolean technicalAllowed = key.startsWith("security.") || key.startsWith("platform.")
                || key.equals("payment.allowed_methods");
            if (!technicalAllowed) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Group may only define technical, security or resource boundary constraints");
            }
            candidate.setTenantId("group");
            candidate.setMaisonId(null);
        } else if (candidate.getTenantId() == null || candidate.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "tenantId is required");
        }

        List<ConfigItem> all = repository.findAll();
        if (!"GROUP".equals(scope)) {
            ConfigItem groupLocked = find(all, candidate.getConfigKey(), "GROUP", "group", null, null, null, null);
            if (groupLocked != null && Boolean.TRUE.equals(groupLocked.getLocked())) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Group constraint is locked and cannot be overridden: " + candidate.getConfigKey());
            }
        }
        if ("CHANNEL".equals(scope) || "BOUTIQUE".equals(scope)) {
            ConfigItem maisonLocked = find(all, candidate.getConfigKey(), "MAISON", candidate.getTenantId(),
                candidate.getMaisonId(), null, null, null);
            if (maisonLocked != null && Boolean.TRUE.equals(maisonLocked.getLocked())) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Maison value is locked and cannot be overridden: " + candidate.getConfigKey());
            }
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
        target.setLocked(Boolean.TRUE.equals(candidate.getLocked()));
        target.setSource(scope);
        target.setVersion(existing == null ? 1 : (existing.getVersion() == null ? 2 : existing.getVersion() + 1));
        return repository.save(target);
    }

    @Transactional
    public void seedDefaultConfig() {
        seed("GROUP", "group", null, null, null, null, "security.require_mfa", "true", true, "GROUP");
        seed("GROUP", "group", null, null, null, null, "payment.allowed_methods", "ALIPAY,WECHAT_PAY,UNIONPAY", true, "GROUP");
        seed("GROUP", "group", null, null, null, null, "platform.data_isolation", "tenant-enforced", true, "GROUP");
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

    private static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
