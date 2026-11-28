package com.deepcommerce.adminbff.domain.adapter;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.util.Base64;

public class AuthConfigEncryptor {

    private static final String ALGORITHM = "AES";
    // 固定 16 字节密钥（生产环境应从 Vault/环境变量读取）
    private static final String DEFAULT_KEY = "DeepCommerce2026";

    public static String encrypt(String plainText) {
        if (plainText == null || plainText.isBlank()) return plainText;
        try {
            SecretKeySpec keySpec = new SecretKeySpec(DEFAULT_KEY.getBytes(), ALGORITHM);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, keySpec);
            byte[] encrypted = cipher.doFinal(plainText.getBytes());
            return Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception e) {
            throw new RuntimeException("Failed to encrypt auth config", e);
        }
    }

    public static String decrypt(String cipherText) {
        if (cipherText == null || cipherText.isBlank()) return cipherText;
        try {
            SecretKeySpec keySpec = new SecretKeySpec(DEFAULT_KEY.getBytes(), ALGORITHM);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, keySpec);
            byte[] decoded = Base64.getDecoder().decode(cipherText);
            return new String(cipher.doFinal(decoded));
        } catch (Exception e) {
            // 解密失败时可能是明文（兼容旧数据），直接返回原值
            return cipherText;
        }
    }
}
