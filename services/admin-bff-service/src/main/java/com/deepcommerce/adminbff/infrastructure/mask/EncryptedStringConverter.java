package com.deepcommerce.adminbff.infrastructure.mask;

import com.deepcommerce.platform.pii.PiiCrypto;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * JPA converter for PII string fields. When PII encryption keys are configured,
 * writes are AES-GCM encrypted and reads transparently decrypt; otherwise legacy
 * plaintext values pass through unchanged for local/dev compatibility.
 */
@Converter
public class EncryptedStringConverter implements AttributeConverter<String, String> {
    @Override
    public String convertToDatabaseColumn(String attribute) {
        if (attribute == null || attribute.isEmpty()) return attribute;
        if (PiiCrypto.isConfigured()) {
            return PiiCrypto.isEncrypted(attribute) ? attribute : PiiCrypto.encrypt(attribute);
        }
        return attribute;
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isEmpty()) return dbData;
        if (PiiCrypto.isEncrypted(dbData)) {
            return PiiCrypto.decrypt(dbData);
        }
        return dbData;
    }
}
