package com.deepcommerce.customer.infrastructure.vault;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Simulates an external Vault (e.g., HashiCorp Vault) for PII storage.
 * In production, this would call Vault API over HTTPS.
 */
@Slf4j
@Component
public class PiiVaultService {

    private final ConcurrentHashMap<String, String> vaultStore = new ConcurrentHashMap<>();

    public String store(String encryptedValue) {
        String ref = "vault://pii/" + UUID.randomUUID().toString().replace("-", "");
        vaultStore.put(ref, encryptedValue);
        log.debug("Stored PII in vault with ref {}", ref);
        return ref;
    }

    public String retrieve(String vaultRef) {
        if (vaultRef == null || !vaultRef.startsWith("vault://")) {
            return null;
        }
        String value = vaultStore.get(vaultRef);
        log.debug("Retrieved PII from vault ref {}", vaultRef);
        return value;
    }

    public void delete(String vaultRef) {
        if (vaultRef != null) {
            vaultStore.remove(vaultRef);
            log.debug("Deleted PII from vault ref {}", vaultRef);
        }
    }
}
