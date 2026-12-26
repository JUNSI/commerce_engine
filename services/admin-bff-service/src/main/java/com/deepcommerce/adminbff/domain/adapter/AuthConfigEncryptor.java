package com.deepcommerce.adminbff.domain.adapter;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;

/**
 * Encrypts adapter authentication attributes at rest.
 *
 * <p>The key must be provided via the {@code CE_AUTH_CONFIG_KEY} environment variable or
 * {@code ce.auth.config.key} system property. The configured value is hashed with SHA-256
 * and truncated to a 16-byte AES key so legacy data encrypted with the previous default key
 * can be migrated without keeping the key in source code.</p>
 */
public class AuthConfigEncryptor {

    private static final String ALGORITHM = "AES";
    private static final String ENV_KEY = "CE_AUTH_CONFIG_KEY";
    private static final String SYSTEM_PROPERTY = "ce.auth.config.key";

    public static String encrypt(String plainText) {
        if (plainText == null || plainText.isBlank()) return plainText;
        try {
            SecretKeySpec keySpec = keySpec();
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, keySpec);
            byte[] encrypted = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(encrypted);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to encrypt auth config", e);
        }
    }

    public static String decrypt(String cipherText) {
        if (cipherText == null || cipherText.isBlank()) return cipherText;
        try {
            SecretKeySpec keySpec = keySpec();
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, keySpec);
            byte[] decoded = Base64.getDecoder().decode(cipherText);
            return new String(cipher.doFinal(decoded), StandardCharsets.UTF_8);
        } catch (Exception e) {
            // Backward compatibility: legacy rows may still be plain text; caller treats as opaque.
            return cipherText;
        }
    }

    private static SecretKeySpec keySpec() {
        String configured = System.getenv(ENV_KEY);
        if (configured == null || configured.isBlank()) {
            configured = System.getProperty(SYSTEM_PROPERTY);
        }
        if (configured == null || configured.isBlank()) {
            throw new IllegalStateException(ENV_KEY + " or " + SYSTEM_PROPERTY + " must be configured");
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(configured.getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(Arrays.copyOf(digest, 16), ALGORITHM);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to derive auth config key", e);
        }
    }
}
