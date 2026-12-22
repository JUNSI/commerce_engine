package com.deepcommerce.apps.integration.connector;

import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves connector authentication headers from a non-secret credential reference.
 * Credential values are never persisted in the database or returned by any API.
 */
@Component
@RequiredArgsConstructor
public class ConnectorCredentialResolver {

    private final Environment environment;

    public record ResolvedAuth(Map<String, String> headers, String errorCode, String errorMessage) {
        public boolean ok() {
            return errorCode == null;
        }
    }

    public ResolvedAuth resolve(ConnectorInstance instance) {
        if (instance == null) {
            return new ResolvedAuth(Map.of(), null, null);
        }
        String mode = instance.getAuthMode() == null || instance.getAuthMode().isBlank()
            ? "NONE" : instance.getAuthMode().trim().toUpperCase(Locale.ROOT);
        if ("NONE".equals(mode)) {
            return new ResolvedAuth(Map.of(), null, null);
        }
        if (!"BEARER".equals(mode) && !"API_KEY".equals(mode)) {
            return new ResolvedAuth(Map.of(), "CONFIG_ERROR", "Unsupported connector auth mode: " + mode);
        }
        String ref = instance.getCredentialRef();
        if (ref == null || ref.isBlank()) {
            return new ResolvedAuth(Map.of(), "CONFIG_ERROR", "Credential reference is required for auth mode " + mode);
        }
        String value = resolveReference(ref.trim());
        if (value == null || value.isBlank()) {
            return new ResolvedAuth(Map.of(), "CONFIG_ERROR",
                "Credential reference could not be resolved: " + ref.trim());
        }
        Map<String, String> headers = new LinkedHashMap<>();
        if ("BEARER".equals(mode)) {
            headers.put("Authorization", "Bearer " + value);
        } else {
            headers.put("X-API-Key", value);
        }
        return new ResolvedAuth(headers, null, null);
    }

    private String resolveReference(String ref) {
        if (ref.startsWith("env:")) {
            String name = ref.substring(4).trim();
            if (name.isEmpty()) return null;
            String value = System.getenv(name);
            if (value == null || value.isBlank()) {
                value = environment == null ? null : environment.getProperty(name);
            }
            return value;
        }
        if (ref.startsWith("config:") || ref.startsWith("secret:")) {
            String name = ref.substring(ref.indexOf(':') + 1).trim();
            if (name.isEmpty() || environment == null) return null;
            return environment.getProperty(name);
        }
        return null;
    }
}
