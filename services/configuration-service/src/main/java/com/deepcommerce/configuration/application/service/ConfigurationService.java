package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.ComplianceRule;
import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import com.deepcommerce.configuration.domain.entity.FeatureFlag;
import com.deepcommerce.configuration.domain.repository.ComplianceRuleRepository;
import com.deepcommerce.configuration.domain.repository.FeatureFlagRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ConfigurationService {
    private final FeatureFlagRepository featureFlagRepository;
    private final ComplianceRuleRepository complianceRuleRepository;

    public Page<FeatureFlag> listFlags(Pageable pageable) {
        return featureFlagRepository.findAll(pageable);
    }

    @Transactional
    public FeatureFlag saveFlag(FeatureFlag flag) {
        return featureFlagRepository.save(flag);
    }

    // This standalone API has no trusted workspace. Scoped operations live in Management.
    private static ResponseStatusException workspaceRequired() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "Verified Management workspace required");
    }

    public Page<ConfigEntry> listConfigs(Pageable pageable) {
        throw workspaceRequired();
    }

    @Transactional
    public ConfigEntry saveConfig(ConfigEntry entry) {
        throw workspaceRequired();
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
        throw workspaceRequired();
    }

    public ComplianceRule findRuleById(Long id) {
        return complianceRuleRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }
}
