package com.deepcommerce.adminbff.infrastructure.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Bounded, cached Consul catalog reader.
 *
 * <p>Consul is an optional discovery source. Requests are bounded by connect/read timeouts
 * and failed lookups are cached briefly so an unavailable Consul never blocks service
 * registry pages or portal summaries.</p>
 */
@Slf4j
@Component
public class ConsulCatalogClient {

    @Value("${spring.cloud.consul.host:localhost}")
    private String consulHost = "localhost";

    @Value("${spring.cloud.consul.port:8500}")
    private int consulPort = 8500;

    @Value("${ce.admin.registry.consul.enabled:true}")
    private boolean consulEnabled = true;

    @Value("${ce.admin.registry.consul.timeout-ms:800}")
    private long timeoutMs = 800;

    @Value("${ce.admin.registry.consul.cache-ttl-ms:15000}")
    private long cacheTtlMs = 15_000;

    private volatile RestTemplate restTemplate;
    private volatile long restTemplateTimeout = -1;
    private volatile CachedCatalog cached;

    public record ConsulCatalog(Set<String> names, boolean available, String reason,
                                Instant checkedAt, String source) {
        public static ConsulCatalog unavailable(String reason, String source) {
            return new ConsulCatalog(Set.of(), false, reason, Instant.now(), source);
        }
    }

    private record CachedCatalog(ConsulCatalog catalog, long expiresAtMillis) {}

    public ConsulCatalog getCatalog() {
        long now = System.currentTimeMillis();
        CachedCatalog snapshot = cached;
        if (snapshot != null && snapshot.expiresAtMillis > now) {
            return snapshot.catalog;
        }
        synchronized (this) {
            now = System.currentTimeMillis();
            snapshot = cached;
            if (snapshot != null && snapshot.expiresAtMillis > now) {
                return snapshot.catalog;
            }
            ConsulCatalog fresh = fetchCatalog();
            cached = new CachedCatalog(fresh, now + Math.max(cacheTtlMs, 0));
            return fresh;
        }
    }

    public Set<String> getServiceNames() {
        return getCatalog().names();
    }

    public void invalidateCache() {
        cached = null;
    }

    private ConsulCatalog fetchCatalog() {
        String source = "consul:" + consulHost + ":" + consulPort;
        if (!consulEnabled) {
            return ConsulCatalog.unavailable("Consul discovery is disabled", source);
        }
        try {
            RestTemplate client = restTemplate();
            @SuppressWarnings("unchecked")
            Map<String, Object> response = client.getForObject(
                    String.format("http://%s:%d/v1/agent/services", consulHost, consulPort), Map.class);
            Set<String> names = new TreeSet<>();
            if (response != null) {
                response.values().stream()
                        .filter(value -> value instanceof Map<?, ?>)
                        .map(value -> ((Map<?, ?>) value).get("Service"))
                        .filter(value -> value != null)
                        .map(String::valueOf)
                        .filter(name -> !name.isBlank() && !name.contains("*"))
                        .forEach(names::add);
            }
            return new ConsulCatalog(Collections.unmodifiableSet(new LinkedHashSet<>(names)),
                    true, null, Instant.now(), source);
        } catch (Exception e) {
            String reason = e.getClass().getSimpleName()
                    + (e.getMessage() == null || e.getMessage().isBlank() ? "" : ": " + e.getMessage());
            log.warn("Consul catalog unavailable from {}: {}", source, reason);
            return ConsulCatalog.unavailable(reason, source);
        }
    }

    private RestTemplate restTemplate() {
        long configured = Math.max(timeoutMs, 50);
        RestTemplate current = restTemplate;
        if (current != null && restTemplateTimeout == configured) {
            return current;
        }
        synchronized (this) {
            if (restTemplate != null && restTemplateTimeout == configured) {
                return restTemplate;
            }
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            int timeout = (int) Math.min(Math.max(configured, 50), Integer.MAX_VALUE);
            factory.setConnectTimeout(timeout);
            factory.setReadTimeout(timeout);
            restTemplate = new RestTemplate(factory);
            restTemplateTimeout = configured;
            return restTemplate;
        }
    }
}
