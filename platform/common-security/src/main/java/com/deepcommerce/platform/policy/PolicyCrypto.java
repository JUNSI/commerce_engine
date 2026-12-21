package com.deepcommerce.platform.policy;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Shared canonical JSON, hashing and policy signature primitives used by Management,
 * Commerce and Payment policy verification. Supports Ed25519 asymmetric signatures
 * (preferred) and HMAC-SHA256 for local/dev compatibility.
 */
public final class PolicyCrypto {
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, true);

    private PolicyCrypto() {
    }

    public static JsonNode parseJson(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("JSON content must not be empty");
        }
        try {
            JsonNode node = MAPPER.readTree(json);
            if (node == null || node.isMissingNode()) {
                throw new IllegalArgumentException("JSON content must not be empty");
            }
            return node;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid JSON content: " + e.getMessage(), e);
        }
    }

    public static String canonicalJson(String json) {
        return canonicalJsonString(parseJson(json));
    }

    public static String canonicalJson(JsonNode node) {
        if (node == null) {
            throw new IllegalArgumentException("JSON content must not be null");
        }
        return canonicalJsonString(node);
    }

    public static String canonicalJsonObject(Object value) {
        try {
            return MAPPER.writeValueAsString(canonicalValue(value));
        } catch (Exception e) {
            throw new IllegalArgumentException("Unable to serialize canonical JSON: " + e.getMessage(), e);
        }
    }

    public static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("Unable to serialize JSON: " + e.getMessage(), e);
        }
    }

    private static String canonicalJsonString(JsonNode node) {
        try {
            return MAPPER.writeValueAsString(canonicalNode(node));
        } catch (Exception e) {
            throw new IllegalArgumentException("Unable to serialize canonical JSON: " + e.getMessage(), e);
        }
    }

    private static Object canonicalNode(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isObject()) {
            Map<String, Object> sorted = new TreeMap<>();
            var fields = node.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                sorted.put(entry.getKey(), canonicalNode(entry.getValue()));
            }
            return sorted;
        }
        if (node.isArray()) {
            List<Object> list = new ArrayList<>(node.size());
            for (JsonNode element : node) {
                list.add(canonicalNode(element));
            }
            return list;
        }
        if (node.isTextual()) {
            return node.textValue();
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isNumber()) {
            return node.numberValue();
        }
        return node.asText();
    }

    private static Object canonicalValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof JsonNode node) {
            return canonicalNode(node);
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                sorted.put(String.valueOf(entry.getKey()), canonicalValue(entry.getValue()));
            }
            return sorted;
        }
        if (value instanceof Iterable<?> iterable) {
            List<Object> list = new ArrayList<>();
            for (Object item : iterable) {
                list.add(canonicalValue(item));
            }
            return list;
        }
        return value;
    }

    public static String contentHash(String contentJson) {
        return sha256Hex(canonicalJson(contentJson));
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((input == null ? "" : input).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    public static String hmacSha256Hex(String message, String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "Policy signing secret is not configured: set ce.policy.signing-secret (or CE_POLICY_SIGNING_SECRET)");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] signature = mac.doFinal((message == null ? "" : message).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(signature);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to compute policy manifest signature", e);
        }
    }

    /** Signs with Ed25519 when a private key is configured, otherwise HMAC-SHA256. */
    public static String sign(String canonicalMessage, String hmacSecret, String privateKeyBase64) {
        if (privateKeyBase64 != null && !privateKeyBase64.isBlank()) {
            try {
                PrivateKey key = decodePrivateKey(privateKeyBase64);
                Signature signature = Signature.getInstance("Ed25519");
                signature.initSign(key);
                signature.update((canonicalMessage == null ? "" : canonicalMessage).getBytes(StandardCharsets.UTF_8));
                return Base64.getEncoder().encodeToString(signature.sign());
            } catch (Exception e) {
                throw new IllegalStateException("Unable to sign policy manifest with Ed25519 key", e);
            }
        }
        return hmacSha256Hex(canonicalMessage, hmacSecret);
    }

    /**
     * Verifies using Ed25519 when a public key is configured; otherwise HMAC-SHA256.
     * Returns false when no verification key exists or the signature does not match.
     */
    public static boolean verify(String canonicalMessage, String signature, String hmacSecret, String publicKeyBase64) {
        if (signature == null || signature.isBlank()) {
            return false;
        }
        if (publicKeyBase64 != null && !publicKeyBase64.isBlank()) {
            try {
                PublicKey key = decodePublicKey(publicKeyBase64);
                byte[] raw = Base64.getDecoder().decode(signature.trim());
                if (raw.length != 64) {
                    return false;
                }
                Signature verifier = Signature.getInstance("Ed25519");
                verifier.initVerify(key);
                verifier.update((canonicalMessage == null ? "" : canonicalMessage).getBytes(StandardCharsets.UTF_8));
                return verifier.verify(raw);
            } catch (Exception e) {
                return false;
            }
        }
        if (hmacSecret == null || hmacSecret.isBlank()) {
            return false;
        }
        try {
            String expected = hmacSha256Hex(canonicalMessage, hmacSecret);
            return constantTimeEquals(expected, signature.trim().toLowerCase());
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static PrivateKey decodePrivateKey(String base64OrPem) throws Exception {
        byte[] der = Base64.getDecoder().decode(stripPem(base64OrPem));
        return KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    public static PublicKey decodePublicKey(String base64OrPem) throws Exception {
        byte[] der = Base64.getDecoder().decode(stripPem(base64OrPem));
        return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(der));
    }

    private static String stripPem(String value) {
        return value
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replaceAll("\\s+", "")
            .trim();
    }

    public static boolean constantTimeEquals(String left, String right) {
        if (left == null || right == null) {
            return false;
        }
        return MessageDigest.isEqual(
                left.getBytes(StandardCharsets.UTF_8),
                right.getBytes(StandardCharsets.UTF_8));
    }

    public static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
