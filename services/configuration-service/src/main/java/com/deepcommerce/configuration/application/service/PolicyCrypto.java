package com.deepcommerce.configuration.application.service;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/**
 * Backward-compatible facade over the shared platform policy crypto primitives.
 */
public final class PolicyCrypto {
    private PolicyCrypto() {
    }

    public static JsonNode parseJson(String json) {
        return com.deepcommerce.platform.policy.PolicyCrypto.parseJson(json);
    }

    public static String canonicalJson(String json) {
        return com.deepcommerce.platform.policy.PolicyCrypto.canonicalJson(json);
    }

    public static String canonicalJson(JsonNode node) {
        return com.deepcommerce.platform.policy.PolicyCrypto.canonicalJson(node);
    }

    public static String canonicalJsonObject(Object value) {
        return com.deepcommerce.platform.policy.PolicyCrypto.canonicalJsonObject(value);
    }

    public static String toJson(Object value) {
        return com.deepcommerce.platform.policy.PolicyCrypto.toJson(value);
    }

    public static String contentHash(String contentJson) {
        return com.deepcommerce.platform.policy.PolicyCrypto.contentHash(contentJson);
    }

    public static String sha256Hex(String input) {
        return com.deepcommerce.platform.policy.PolicyCrypto.sha256Hex(input);
    }

    public static String hmacSha256Hex(String message, String secret) {
        return com.deepcommerce.platform.policy.PolicyCrypto.hmacSha256Hex(message, secret);
    }

    public static String sign(String canonicalMessage, String hmacSecret, String privateKeyBase64) {
        return com.deepcommerce.platform.policy.PolicyCrypto.sign(canonicalMessage, hmacSecret, privateKeyBase64);
    }

    public static boolean verify(String canonicalMessage, String signature, String hmacSecret, String publicKeyBase64) {
        return com.deepcommerce.platform.policy.PolicyCrypto.verify(canonicalMessage, signature, hmacSecret, publicKeyBase64);
    }

    public static boolean constantTimeEquals(String left, String right) {
        return com.deepcommerce.platform.policy.PolicyCrypto.constantTimeEquals(left, right);
    }

    public static boolean isBlank(String value) {
        return com.deepcommerce.platform.policy.PolicyCrypto.isBlank(value);
    }
}
