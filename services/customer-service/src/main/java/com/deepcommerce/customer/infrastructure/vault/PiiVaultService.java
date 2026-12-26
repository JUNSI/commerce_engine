package com.deepcommerce.customer.infrastructure.vault;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * PII storage backed by HashiCorp Vault KV v2 HTTP API.
 *
 * <p>When {@code ce.vault.enabled=true} all store/retrieve/delete operations call
 * {@code {ce.vault.addr}/v1/{ce.vault.kv-prefix}/{id}} with the configured Vault token.
 * Local/unit profiles may leave it disabled to use an in-memory map; production must enable
 * Vault and must never rely on the in-memory fallback.</p>
 */
@Slf4j
@Component
public class PiiVaultService {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ConcurrentHashMap<String, String> localFallback = new ConcurrentHashMap<>();
    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build();

    @Value("${ce.vault.enabled:false}")
    private boolean enabled;

    @Value("${ce.vault.addr:http://127.0.0.1:8200}")
    private String vaultAddr;

    @Value("${ce.vault.token:}")
    private String vaultToken;

    @Value("${ce.vault.kv-prefix:secret/data/commerce/pii}")
    private String kvPrefix;

    @Value("${ce.vault.timeout-seconds:5}")
    private long timeoutSeconds;

    public String store(String encryptedValue) {
        if (!enabled) {
            String ref = "vault://pii/" + UUID.randomUUID().toString().replace("-", "");
            localFallback.put(ref, encryptedValue);
            log.warn("ce.vault.enabled=false; storing PII in in-memory fallback (local/test only)");
            return ref;
        }
        requireToken();
        String id = UUID.randomUUID().toString().replace("-", "");
        String ref = "vault://pii/" + id;
        try {
            String body = objectMapper.writeValueAsString(
                java.util.Map.of("data", java.util.Map.of("value", encryptedValue == null ? "" : encryptedValue)));
            HttpRequest request = builder(path(id))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Vault KV store failed with HTTP " + response.statusCode());
            }
            log.debug("Stored PII in Vault with ref {}", ref);
            return ref;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to store PII in Vault", e);
        }
    }

    public String retrieve(String vaultRef) {
        if (vaultRef == null || !vaultRef.startsWith("vault://pii/")) {
            return null;
        }
        if (!enabled) {
            return localFallback.get(vaultRef);
        }
        requireToken();
        String id = idFromRef(vaultRef);
        try {
            HttpRequest request = builder(path(id)).GET().build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) {
                return null;
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Vault KV retrieve failed with HTTP " + response.statusCode());
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode value = root.path("data").path("data").path("value");
            return value.isMissingNode() || value.isNull() ? null : value.asText();
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to retrieve PII from Vault", e);
        }
    }

    public void delete(String vaultRef) {
        if (vaultRef == null || !vaultRef.startsWith("vault://pii/")) {
            return;
        }
        if (!enabled) {
            localFallback.remove(vaultRef);
            return;
        }
        requireToken();
        String id = idFromRef(vaultRef);
        try {
            HttpRequest request = builder(path(id)).DELETE().build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 204 && response.statusCode() != 200 && response.statusCode() != 404) {
                throw new IllegalStateException("Vault KV delete failed with HTTP " + response.statusCode());
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to delete PII from Vault", e);
        }
    }

    private HttpRequest.Builder builder(String path) {
        String base = vaultAddr == null ? "http://127.0.0.1:8200" : vaultAddr.replaceAll("/+$", "");
        return HttpRequest.newBuilder(URI.create(base + path))
            .timeout(Duration.ofSeconds(Math.max(timeoutSeconds, 1)))
            .header("X-Vault-Token", vaultToken);
    }

    private String path(String id) {
        String prefix = kvPrefix == null || kvPrefix.isBlank() ? "secret/data/commerce/pii" : kvPrefix.replaceAll("^/+|/+$", "");
        return "/v1/" + prefix + "/" + id;
    }

    private String idFromRef(String ref) {
        return ref.substring("vault://pii/".length());
    }

    private void requireToken() {
        if (vaultToken == null || vaultToken.isBlank()) {
            throw new IllegalStateException("ce.vault.token is required when ce.vault.enabled=true");
        }
    }
}
