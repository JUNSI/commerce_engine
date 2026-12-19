package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.ConfigItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ConfigItemRepository extends JpaRepository<ConfigItem, Long> {
    List<ConfigItem> findByTenantIdAndMaisonIdOrderByConfigKeyAscScopeLevelAsc(String tenantId, String maisonId);
    Optional<ConfigItem> findFirstByScopeLevelAndTenantIdAndMaisonIdIsNullAndConfigKey(String scopeLevel, String tenantId, String configKey);
    Optional<ConfigItem> findFirstByScopeLevelAndTenantIdAndMaisonIdAndConfigKey(String scopeLevel, String tenantId, String maisonId, String configKey);
    Optional<ConfigItem> findFirstByScopeLevelAndTenantIdAndMaisonIdAndChannelTypeAndChannelInstanceIsNullAndBoutiqueCodeIsNullAndConfigKey(
            String scopeLevel, String tenantId, String maisonId, String channelType, String configKey);
    Optional<ConfigItem> findFirstByScopeLevelAndTenantIdAndMaisonIdAndChannelTypeAndChannelInstanceAndBoutiqueCodeIsNullAndConfigKey(
            String scopeLevel, String tenantId, String maisonId, String channelType, String channelInstance, String configKey);
    Optional<ConfigItem> findFirstByScopeLevelAndTenantIdAndMaisonIdAndChannelTypeAndChannelInstanceAndBoutiqueCodeAndConfigKey(
            String scopeLevel, String tenantId, String maisonId, String channelType, String channelInstance, String boutiqueCode, String configKey);
}
