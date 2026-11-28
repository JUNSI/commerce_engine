package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.FeatureFlag;
import com.deepcommerce.configuration.domain.repository.FeatureFlagRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class CanaryEvaluator {
    private final FeatureFlagRepository repository;

    public boolean isEnabled(String flagKey, String userId) {
        FeatureFlag flag = repository.findByFlagKey(flagKey).orElse(null);
        if (flag == null || !flag.isEnabled()) {
            return false;
        }
        // White list takes precedence
        if (flag.getWhiteList() != null && !flag.getWhiteList().isBlank()) {
            List<String> whitelist = Arrays.asList(flag.getWhiteList().split(","));
            if (whitelist.contains(userId)) {
                return true;
            }
        }
        // Grayscale percentage
        int gray = flag.getGrayScalePercent() != null ? flag.getGrayScalePercent() : 0;
        if (gray <= 0) {
            return false;
        }
        if (gray >= 100) {
            return true;
        }
        int hash = Math.abs(userId.hashCode()) % 100;
        return hash < gray;
    }

    public boolean isEnabled(String flagKey) {
        FeatureFlag flag = repository.findByFlagKey(flagKey).orElse(null);
        return flag != null && flag.isEnabled();
    }
}
