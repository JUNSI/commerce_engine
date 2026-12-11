package com.deepcommerce.apps.commerce.ownership;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages order export artifact storage.
 */
@Component
public class OrderExportArtifacts {

    private final Map<String, byte[]> storage = new ConcurrentHashMap<>();

    public void store(String artifactId, byte[] content) {
        storage.put(artifactId, content);
    }

    public byte[] retrieve(String artifactId) {
        return storage.get(artifactId);
    }
}
