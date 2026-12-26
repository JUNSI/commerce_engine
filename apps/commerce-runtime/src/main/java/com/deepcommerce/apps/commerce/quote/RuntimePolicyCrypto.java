package com.deepcommerce.apps.commerce.quote;

import com.fasterxml.jackson.databind.JsonNode;

/** Facade over shared canonical JSON / policy signature helpers. */
final class RuntimePolicyCrypto {
    private RuntimePolicyCrypto() {}

    static JsonNode parse(String json) {
        return com.deepcommerce.platform.policy.PolicyCrypto.parseJson(json);
    }

    static String canonicalJson(String json) {
        return com.deepcommerce.platform.policy.PolicyCrypto.canonicalJson(json);
    }

    static String canonicalJson(JsonNode node) {
        return com.deepcommerce.platform.policy.PolicyCrypto.canonicalJson(node);
    }

    static String sha256Hex(String value) {
        return com.deepcommerce.platform.policy.PolicyCrypto.sha256Hex(value);
    }

    static String hmacSha256Hex(String message, String secret) {
        return com.deepcommerce.platform.policy.PolicyCrypto.hmacSha256Hex(message, secret);
    }

    static boolean constantTimeEquals(String left, String right) {
        return com.deepcommerce.platform.policy.PolicyCrypto.constantTimeEquals(left, right);
    }
}
