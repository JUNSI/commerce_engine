package com.deepcommerce.apps.management.pii;

import com.deepcommerce.platform.pii.PiiCrypto;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Configures PII field encryption keys for management-runtime entities. */
@Slf4j
@Component
public class PiiEncryptionInitializer {
    @Value("${ce.pii.encryption.key:${CE_PII_ENCRYPTION_KEY:}}")
    private String key;

    @Value("${ce.pii.encryption.previous-key:${CE_PII_ENCRYPTION_KEY_PREVIOUS:}}")
    private String previousKey;

    @PostConstruct
    void initialize() {
        PiiCrypto.configure(key, previousKey);
        if (PiiCrypto.isConfigured()) {
            log.info("Management runtime PII field encryption configured");
        }
    }
}
