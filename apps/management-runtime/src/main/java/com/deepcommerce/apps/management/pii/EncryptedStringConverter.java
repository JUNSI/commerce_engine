package com.deepcommerce.apps.management.pii;

import com.deepcommerce.platform.pii.PiiCrypto;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** JPA PII field encryption converter for management-runtime entities (AES-GCM when keys configured). */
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
        if (PiiCrypto.isEncrypted(dbData)) return PiiCrypto.decrypt(dbData);
        return dbData;
    }
}
