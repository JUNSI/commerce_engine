package com.deepcommerce.adminbff.infrastructure.config;

import com.deepcommerce.platform.pii.PiiCrypto;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Configures PII field encryption keys from non-secret env/config references at startup.
 * When ce.pii.encryption.required=true startup fails if no key is configured.
 */
@Slf4j
@Component
public class PiiEncryptionInitializer {
    @Value("${ce.pii.encryption.key:${CE_PII_ENCRYPTION_KEY:}}")
    private String key;

    @Value("${ce.pii.encryption.previous-key:${CE_PII_ENCRYPTION_KEY_PREVIOUS:}}")
    private String previousKey;

    @Value("${ce.pii.encryption.required:false}")
    private boolean required;

    @PostConstruct
    void initialize() {
        PiiCrypto.configure(key, previousKey);
        if (required && !PiiCrypto.isConfigured()) {
            throw new IllegalStateException("PII encryption is required but CE_PII_ENCRYPTION_KEY is not configured");
        }
        log.info("PII field encryption configured={}, rotationPrevious={}", PiiCrypto.isConfigured(), previousKey != null && !previousKey.isBlank());
    }
}
