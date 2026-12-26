package com.deepcommerce.platform.pii;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/**
 * Field-level PII encryption/tokenization utility.
 * AES-256-GCM with random IV for reversible encrypted fields (prefix {@code enc:v1:}),
 * deterministic HMAC-SHA256 tokens (prefix {@code tok:v1:}) for searchable identifiers,
 * and multi-key decryption for zero-downtime key rotation.
 */
public final class PiiCrypto {

    public static final String ENCRYPTED_PREFIX = "enc:v1:";
    public static final String TOKEN_PREFIX = "tok:v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private static volatile byte[] currentKey;
    private static volatile byte[] previousKey;

    private PiiCrypto() {}

    public static void configure(String currentKeyMaterial, String previousKeyMaterial) {
        currentKey = normalizeKey(currentKeyMaterial);
        previousKey = normalizeKey(previousKeyMaterial);
    }

    public static boolean isConfigured() {
        return currentKey != null && currentKey.length >= 32;
    }

    public static String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isEmpty()) return plaintext;
        if (isEncrypted(plaintext)) return plaintext;
        byte[] key = requireKey(currentKey);
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);
            return ENCRYPTED_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("PII encryption failed", e);
        }
    }

    public static String decrypt(String value) {
        if (value == null || !isEncrypted(value)) return value;
        List<byte[]> keys = new ArrayList<>();
        if (currentKey != null) keys.add(currentKey);
        if (previousKey != null) keys.add(previousKey);
        if (keys.isEmpty()) throw new IllegalStateException("PII encryption key is not configured");
        String payload = value.substring(ENCRYPTED_PREFIX.length());
        byte[] combined;
        try {
            combined = Base64.getUrlDecoder().decode(payload);
        } catch (Exception e) {
            throw new IllegalStateException("PII ciphertext is malformed", e);
        }
        if (combined.length < IV_BYTES + 16) throw new IllegalStateException("PII ciphertext is too short");
        for (byte[] key : keys) {
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(TAG_BITS, java.util.Arrays.copyOfRange(combined, 0, IV_BYTES)));
                byte[] plain = cipher.doFinal(java.util.Arrays.copyOfRange(combined, IV_BYTES, combined.length));
                return new String(plain, StandardCharsets.UTF_8);
            } catch (Exception ignored) {
                // try next key for rotation
            }
        }
        throw new IllegalStateException("PII ciphertext could not be decrypted with active keys");
    }

    public static boolean isEncrypted(String value) {
        return value != null && value.startsWith(ENCRYPTED_PREFIX);
    }

    /** Deterministic searchable token for exact-match lookup; never reversible. */
    public static String tokenize(String value) {
        if (value == null || value.isEmpty()) return value;
        byte[] key = requireKey(currentKey);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return TOKEN_PREFIX + HexFormat.of().formatHex(mac.doFinal(value.trim().getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("PII tokenization failed", e);
        }
    }

    private static byte[] requireKey(byte[] key) {
        if (key == null || key.length < 32) {
            throw new IllegalStateException("PII encryption key is not configured (minimum 32 bytes)");
        }
        return key.length == 32 ? key : java.util.Arrays.copyOf(key, 32);
    }

    private static byte[] normalizeKey(String material) {
        if (material == null || material.isBlank()) return null;
        String trimmed = material.trim();
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(trimmed);
        } catch (Exception e) {
            raw = trimmed.getBytes(StandardCharsets.UTF_8);
        }
        try {
            if (raw.length == 32) return raw;
            return MessageDigest.getInstance("SHA-256").digest(raw);
        } catch (Exception e) {
            throw new IllegalStateException("PII key derivation failed", e);
        }
    }
}
