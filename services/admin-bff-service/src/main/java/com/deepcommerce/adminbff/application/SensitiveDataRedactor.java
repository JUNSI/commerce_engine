package com.deepcommerce.adminbff.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Redacts credentials and sensitive personal data before audit snapshots are persisted.
 * Never call this for business processing; audit storage only.
 */
@Component
@RequiredArgsConstructor
public class SensitiveDataRedactor {

    private static final String REDACTED = "[REDACTED]";
    private static final String REDACTED_JWT = "[REDACTED_JWT]";

    private static final Map<String, String> SENSITIVE_KEY_HINTS = Map.ofEntries(
            Map.entry("password", REDACTED),
            Map.entry("passwd", REDACTED),
            Map.entry("pwd", REDACTED),
            Map.entry("secret", REDACTED),
            Map.entry("token", REDACTED),
            Map.entry("authorization", REDACTED),
            Map.entry("cookie", REDACTED),
            Map.entry("credential", REDACTED),
            Map.entry("apikey", REDACTED),
            Map.entry("accesskey", REDACTED),
            Map.entry("privatekey", REDACTED),
            Map.entry("jwt", REDACTED),
            Map.entry("bearer", REDACTED),
            Map.entry("otp", REDACTED),
            Map.entry("pin", REDACTED),
            Map.entry("cvv", REDACTED),
            Map.entry("cvc", REDACTED),
            Map.entry("cardnumber", REDACTED),
            Map.entry("idnumber", REDACTED),
            Map.entry("idcard", REDACTED),
            Map.entry("phone", REDACTED),
            Map.entry("mobile", REDACTED),
            Map.entry("email", REDACTED)
    );

    private static final Pattern BEARER_PATTERN = Pattern.compile(
            "(?i)bearer\\s+[A-Za-z0-9._~+/=-]+");
    private static final Pattern JWT_PATTERN = Pattern.compile(
            "eyJ[A-Za-z0-9_-]{4,}\\.[A-Za-z0-9_-]{4,}\\.[A-Za-z0-9_-]*");
    private static final Pattern INLINE_SECRET_PATTERN = Pattern.compile(
            "(?i)(password|passwd|pwd|token|secret|authorization|cookie)\\s*[:=]\\s*(\"[^\"]*\"|[^,\\s;}]+)");

    private final ObjectMapper objectMapper;

    public String redactObject(Object value) {
        if (value == null) {
            return null;
        }
        try {
            JsonNode node = objectMapper.valueToTree(value);
            JsonNode redacted = redactNode(node);
            return objectMapper.writeValueAsString(redacted);
        } catch (Exception e) {
            // Never fall back to toString() for credentials-bearing request DTOs.
            return "[UNSERIALIZABLE]";
        }
    }

    public String redactSnapshot(String snapshot) {
        if (snapshot == null || snapshot.isEmpty()) {
            return snapshot;
        }
        String trimmed = snapshot.trim();
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            try {
                JsonNode node = objectMapper.readTree(trimmed);
                return objectMapper.writeValueAsString(redactNode(node));
            } catch (Exception ignored) {
                // Fall through to string scrubbing.
            }
        }
        return scrubString(snapshot);
    }

    public JsonNode redactNode(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isObject()) {
            ObjectNode object = (ObjectNode) node;
            Iterator<Map.Entry<String, JsonNode>> fields = object.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                if (isSensitiveKey(entry.getKey())) {
                    entry.setValue(new TextNode(REDACTED));
                } else {
                    entry.setValue(redactNode(entry.getValue()));
                }
            }
            return object;
        }
        if (node.isArray()) {
            ArrayNode array = (ArrayNode) node;
            for (int i = 0; i < array.size(); i++) {
                array.set(i, redactNode(array.get(i)));
            }
            return array;
        }
        if (node.isTextual()) {
            return new TextNode(scrubString(node.asText()));
        }
        return node;
    }

    private boolean isSensitiveKey(String key) {
        if (key == null) {
            return false;
        }
        String normalized = key.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        for (String hint : SENSITIVE_KEY_HINTS.keySet()) {
            if (normalized.contains(hint)) {
                return true;
            }
        }
        return false;
    }

    private String scrubString(String value) {
        if (value == null) {
            return null;
        }
        String scrubbed = BEARER_PATTERN.matcher(value).replaceAll("Bearer " + REDACTED);
        scrubbed = JWT_PATTERN.matcher(scrubbed).replaceAll(REDACTED_JWT);
        scrubbed = INLINE_SECRET_PATTERN.matcher(scrubbed).replaceAll("$1=" + REDACTED);
        return scrubbed;
    }
}
