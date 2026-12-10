package com.deepcommerce.common.persistence.flyway;

import lombok.Builder;
import lombok.Value;

/**
 * Runtime-specific settings for migration composition.
 */
@Value
@Builder
public class ApplicationRuntimeSettings {
    String applicationName;
    boolean skipLegacyCheck;
    boolean baselineOnMigrate;
}
