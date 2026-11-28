package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.ComplianceRule;
import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import com.deepcommerce.configuration.domain.entity.FeatureFlag;
import com.deepcommerce.configuration.domain.repository.ComplianceRuleRepository;
import com.deepcommerce.configuration.domain.repository.ConfigEntryRepository;
import com.deepcommerce.configuration.domain.repository.FeatureFlagRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ConfigurationService {
    private final FeatureFlagRepository featureFlagRepository;
    private final ConfigEntryRepository configEntryRepository;
    private final ComplianceRuleRepository complianceRuleRepository;

    public Page<FeatureFlag> listFlags(Pageable pageable) {
        return featureFlagRepository.findAll(pageable);
    }

    @Transactional
    public FeatureFlag saveFlag(FeatureFlag flag) {
        return featureFlagRepository.save(flag);
    }

    public Page<ConfigEntry> listConfigs(Pageable pageable) {
        return configEntryRepository.findAll(pageable);
    }

    @Transactional
    public ConfigEntry saveConfig(ConfigEntry entry) {
        return configEntryRepository.save(entry);
    }

    public Page<ComplianceRule> listRules(Pageable pageable) {
        return complianceRuleRepository.findAll(pageable);
    }

    @Transactional
    public ComplianceRule saveRule(ComplianceRule rule) {
        return complianceRuleRepository.save(rule);
    }

    public FeatureFlag findFlagById(Long id) {
        return featureFlagRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }

    public ConfigEntry findConfigById(Long id) {
        return configEntryRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }

    public ComplianceRule findRuleById(Long id) {
        return complianceRuleRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }
}
