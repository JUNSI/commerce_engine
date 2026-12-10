package com.deepcommerce.platform.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "ce.runtime.enabled", havingValue = "true")
public class RuntimeModeConfig {
    // Beans only active in runtime aggregation mode
}
