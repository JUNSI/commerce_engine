package com.deepcommerce.adminbff.application.catalog;

import com.deepcommerce.adminbff.application.catalog.ServiceDiscoverySnapshot.DiscoveredWorkload;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Read-only Kubernetes service discovery for the Admin Console service catalog.
 *
 * <p>Uses the in-cluster ServiceAccount token/CA with namespace-scoped read permissions for
 * Deployments, Services and EndpointSlices. No heavyweight Kubernetes client dependency is
 * required. Errors are returned as an explicit unavailable snapshot so callers can fall back
 * without blocking the console or faking healthy workloads.</p>
 */
@Slf4j
@Component
public class KubernetesDiscoveryProvider implements ServiceDiscoveryProvider {

    private static final Pattern SAFE_NAMESPACE = Pattern.compile("^[a-z0-9]([-a-z0-9]*[a-z0-9])?$");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Value("${ce.admin.service-registry.kubernetes.enabled:false}")
    private boolean enabled = false;

    @Value("${ce.admin.service-registry.kubernetes.api-url:}")
    private String apiUrl = "";

    @Value("${ce.admin.service-registry.kubernetes.namespace:}")
    private String configuredNamespace = "";

    @Value("${ce.admin.service-registry.kubernetes.token:}")
    private String staticToken = "";

    @Value("${ce.admin.service-registry.kubernetes.token-file:/var/run/secrets/kubernetes.io/serviceaccount/token}")
    private String tokenFile = "/var/run/secrets/kubernetes.io/serviceaccount/token";

    @Value("${ce.admin.service-registry.kubernetes.ca-file:/var/run/secrets/kubernetes.io/serviceaccount/ca.crt}")
    private String caFile = "/var/run/secrets/kubernetes.io/serviceaccount/ca.crt";

    @Value("${ce.admin.service-registry.kubernetes.namespace-file:/var/run/secrets/kubernetes.io/serviceaccount/namespace}")
    private String namespaceFile = "/var/run/secrets/kubernetes.io/serviceaccount/namespace";

    @Value("${ce.admin.service-registry.kubernetes.timeout-ms:1500}")
    private long timeoutMs = 1500;

    @Value("${ce.admin.service-registry.kubernetes.cache-ttl-ms:15000}")
    private long cacheTtlMs = 15000;

    private volatile HttpClient httpClient;
    private volatile String httpClientKey;
    private volatile CachedSnapshot cached;

    private record CachedSnapshot(ServiceDiscoverySnapshot snapshot, long expiresAtMillis) {
    }

    @Override
    public String source() {
        return "kubernetes";
    }

    public boolean isEnabled() {
        return enabled;
    }

    public String configuredNamespace() {
        return resolveNamespace();
    }

    public String effectiveApiUrl() {
        return resolveApiUrl();
    }

    public void invalidateCache() {
        cached = null;
    }

    @Override
    public ServiceDiscoverySnapshot discover() {
        if (!enabled) {
            return ServiceDiscoverySnapshot.unavailable("kubernetes",
                    "Kubernetes discovery is disabled (ce.admin.service-registry.kubernetes.enabled=false)",
                    resolveNamespace());
        }
        long now = System.currentTimeMillis();
        CachedSnapshot snapshot = cached;
        if (snapshot != null && snapshot.expiresAtMillis > now) {
            return snapshot.snapshot();
        }
        synchronized (this) {
            now = System.currentTimeMillis();
            snapshot = cached;
            if (snapshot != null && snapshot.expiresAtMillis > now) {
                return snapshot.snapshot();
            }
            ServiceDiscoverySnapshot fresh = fetch();
            cached = new CachedSnapshot(fresh, now + Math.max(cacheTtlMs, 0));
            return fresh;
        }
    }

    private ServiceDiscoverySnapshot fetch() {
        String namespace = resolveNamespace();
        String baseUrl = resolveApiUrl();
        String token = resolveToken();
        if (token == null || token.isBlank()) {
            return ServiceDiscoverySnapshot.unavailable("kubernetes",
                    "Kubernetes service account token is not configured or readable", namespace);
        }
        try {
            HttpClient client = client(baseUrl);
            JsonNode deployments = getJson(client, baseUrl, namespace, "/apis/apps/v1/namespaces/%s/deployments", token);
            JsonNode services = getJson(client, baseUrl, namespace, "/api/v1/namespaces/%s/services", token);
            JsonNode slices = getJson(client, baseUrl, namespace, "/apis/discovery.k8s.io/v1/namespaces/%s/endpointslices", token);
            Map<String, DiscoveredWorkload> workloads = mergeWorkloads(namespace, deployments, services, slices);
            return new ServiceDiscoverySnapshot("kubernetes", true, null, namespace, Instant.now(), workloads);
        } catch (Exception e) {
            String reason = e.getClass().getSimpleName()
                    + (e.getMessage() == null || e.getMessage().isBlank() ? "" : ": " + e.getMessage());
            log.warn("Kubernetes discovery unavailable: {}", reason);
            return ServiceDiscoverySnapshot.unavailable("kubernetes", reason, namespace);
        }
    }

    private JsonNode getJson(HttpClient client, String baseUrl, String namespace, String pathTemplate, String token)
            throws Exception {
        String path = String.format(pathTemplate, URLEncoder.encode(namespace, StandardCharsets.UTF_8));
        URI uri = URI.create(baseUrl + path);
        Duration timeout = Duration.ofMillis(Math.max(timeoutMs, 100));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("Kubernetes API " + path + " returned HTTP " + response.statusCode());
        }
        return MAPPER.readTree(response.body() == null || response.body().isBlank() ? "{}" : response.body());
    }

    private Map<String, DiscoveredWorkload> mergeWorkloads(String namespace, JsonNode deployments,
                                                           JsonNode services, JsonNode slices) {
        Map<String, WorkloadBuilder> builders = new LinkedHashMap<>();
        for (JsonNode item : arrayItems(deployments)) {
            String name = text(item.path("metadata").path("name"));
            if (name == null) continue;
            WorkloadBuilder builder = builders.computeIfAbsent(name, key -> new WorkloadBuilder(key, namespace));
            builder.deploymentName = name;
            builder.labels = stringMap(item.path("metadata").path("labels"));
            JsonNode spec = item.path("spec");
            builder.desiredReplicas = spec.has("replicas") ? spec.path("replicas").asInt(1) : 1;
            JsonNode status = item.path("status");
            builder.readyReplicas = status.path("readyReplicas").asInt(0);
            builder.availableReplicas = status.path("availableReplicas").asInt(0);
            builder.updatedReplicas = status.path("updatedReplicas").asInt(0);
            JsonNode containers = spec.path("template").path("spec").path("containers");
            if (containers.isArray() && !containers.isEmpty()) {
                builder.image = text(containers.get(0).path("image"));
            }
            builder.version = firstNonBlank(builder.labels.get("app.kubernetes.io/version"),
                    imageTag(builder.image), builder.labels.get("version"));
            List<String> conditions = new ArrayList<>();
            boolean available = false;
            for (JsonNode condition : arrayItems(status.path("conditions"))) {
                String type = text(condition.path("type"));
                String condStatus = text(condition.path("status"));
                String reason = text(condition.path("reason"));
                if (type != null) {
                    conditions.add(type + "=" + (condStatus == null ? "Unknown" : condStatus)
                            + (reason == null ? "" : "(" + reason + ")"));
                }
                if ("Available".equalsIgnoreCase(type) && "True".equalsIgnoreCase(condStatus)) {
                    available = true;
                }
            }
            builder.conditions = conditions;
            builder.deploymentAvailable = available || builder.availableReplicas > 0;
        }

        for (JsonNode item : arrayItems(services)) {
            String name = text(item.path("metadata").path("name"));
            if (name == null) continue;
            WorkloadBuilder builder = findOrCreateForService(builders, namespace, name);
            builder.serviceName = name;
            builder.labels = builder.labels.isEmpty() ? stringMap(item.path("metadata").path("labels")) : builder.labels;
            builder.clusterIP = text(item.path("spec").path("clusterIP"));
            List<Integer> ports = new ArrayList<>();
            for (JsonNode port : arrayItems(item.path("spec").path("ports"))) {
                if (port.has("port") && port.path("port").isInt()) {
                    ports.add(port.path("port").asInt());
                }
            }
            builder.servicePorts = ports;
        }

        for (JsonNode item : arrayItems(slices)) {
            String serviceName = text(item.path("metadata").path("labels").path("kubernetes.io/service-name"));
            if (serviceName == null) serviceName = text(item.path("metadata").path("name"));
            if (serviceName == null) continue;
            WorkloadBuilder builder = findOrCreateForService(builders, namespace, serviceName);
            if (builder.serviceName == null) builder.serviceName = serviceName;
            for (JsonNode endpoint : arrayItems(item.path("endpoints"))) {
                builder.endpointTotal++;
                JsonNode conditions = endpoint.path("conditions");
                if (conditions.path("ready").asBoolean(false)) builder.endpointReady++;
                if (conditions.path("serving").asBoolean(false)) builder.endpointServing++;
            }
        }

        Map<String, DiscoveredWorkload> result = new LinkedHashMap<>();
        for (WorkloadBuilder builder : builders.values()) {
            DiscoveredWorkload workload = builder.build();
            String key = workload.serviceName() != null ? workload.serviceName() : workload.deploymentName();
            result.put(key, workload);
            if (workload.deploymentName() != null && !workload.deploymentName().equals(key)) {
                result.putIfAbsent(workload.deploymentName(), workload);
            }
        }
        return result;
    }

    private WorkloadBuilder findOrCreateForService(Map<String, WorkloadBuilder> builders, String namespace,
                                                   String serviceName) {
        WorkloadBuilder direct = builders.get(serviceName);
        if (direct != null) return direct;
        for (WorkloadBuilder candidate : builders.values()) {
            if (serviceName.equals(candidate.labels.get("app"))
                    || serviceName.equals(candidate.labels.get("app.kubernetes.io/name"))
                    || serviceName.equals(candidate.labels.get("app.kubernetes.io/instance"))) {
                return candidate;
            }
        }
        WorkloadBuilder created = new WorkloadBuilder(null, namespace);
        builders.put(serviceName, created);
        return created;
    }

    private static List<JsonNode> arrayItems(JsonNode node) {
        List<JsonNode> items = new ArrayList<>();
        if (node == null || node.isMissingNode() || node.isNull()) {
            return items;
        }
        if (node.isArray()) {
            node.forEach(items::add);
            return items;
        }
        JsonNode array = node.path("items");
        if (array.isArray()) {
            array.forEach(items::add);
        }
        return items;
    }

    private static Map<String, String> stringMap(JsonNode node) {
        Map<String, String> map = new LinkedHashMap<>();
        if (node != null && node.isObject()) {
            node.fields().forEachRemaining(entry -> {
                if (entry.getValue() != null && !entry.getValue().isNull()) {
                    map.put(entry.getKey(), entry.getValue().asText());
                }
            });
        }
        return map;
    }

    private static String text(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return null;
        String value = node.asText("");
        return value.isBlank() ? null : value.trim();
    }

    private static String imageTag(String image) {
        if (image == null) return null;
        String withoutDigest = image.contains("@") ? image.substring(0, image.indexOf('@')) : image;
        int slash = withoutDigest.lastIndexOf('/');
        int colon = withoutDigest.lastIndexOf(':');
        if (colon > slash && colon < withoutDigest.length() - 1) {
            return withoutDigest.substring(colon + 1);
        }
        return null;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }

    private String resolveNamespace() {
        if (configuredNamespace != null && !configuredNamespace.isBlank()) {
            return validateNamespace(configuredNamespace.trim());
        }
        try {
            Path file = Path.of(namespaceFile);
            if (Files.isReadable(file)) {
                String value = Files.readString(file, StandardCharsets.UTF_8).trim();
                if (!value.isEmpty()) return validateNamespace(value);
            }
        } catch (Exception ignored) {
        }
        return "default";
    }

    private static String validateNamespace(String namespace) {
        return SAFE_NAMESPACE.matcher(namespace).matches() ? namespace : "default";
    }

    private String resolveApiUrl() {
        if (apiUrl != null && !apiUrl.isBlank()) {
            return trimTrailingSlash(apiUrl.trim());
        }
        String host = System.getenv("KUBERNETES_SERVICE_HOST");
        String port = System.getenv("KUBERNETES_SERVICE_PORT");
        if (host != null && !host.isBlank() && port != null && !port.isBlank()) {
            return trimTrailingSlash("https://" + host + ":" + port);
        }
        return "https://kubernetes.default.svc";
    }

    private static String trimTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private String resolveToken() {
        if (staticToken != null && !staticToken.isBlank()) {
            return staticToken.trim();
        }
        try {
            Path file = Path.of(tokenFile);
            if (Files.isReadable(file)) {
                return Files.readString(file, StandardCharsets.UTF_8).trim();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private HttpClient client(String baseUrl) throws Exception {
        String key = baseUrl + "|" + Math.max(timeoutMs, 100) + "|" + (caFile == null ? "" : caFile);
        HttpClient current = httpClient;
        if (current != null && key.equals(httpClientKey)) {
            return current;
        }
        synchronized (this) {
            if (httpClient != null && key.equals(httpClientKey)) {
                return httpClient;
            }
            HttpClient.Builder builder = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(Math.max(timeoutMs, 100)))
                    .followRedirects(HttpClient.Redirect.NEVER);
            if (baseUrl.startsWith("https://") && caFile != null && !caFile.isBlank() && Files.isReadable(Path.of(caFile))) {
                builder.sslContext(sslContext(caFile));
            }
            httpClient = builder.build();
            httpClientKey = key;
            return httpClient;
        }
    }

    private static SSLContext sslContext(String caCertPath) throws Exception {
        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
        keyStore.load(null, null);
        try (InputStream in = Files.newInputStream(Path.of(caCertPath))) {
            Collection<? extends Certificate> certificates = factory.generateCertificates(in);
            int index = 0;
            for (Certificate certificate : certificates) {
                keyStore.setCertificateEntry("ce-k8s-ca-" + (index++), certificate);
            }
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(keyStore);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, tmf.getTrustManagers(), null);
        return context;
    }

    private static final class WorkloadBuilder {
        String serviceName;
        String deploymentName;
        String namespace;
        int desiredReplicas;
        int readyReplicas;
        int availableReplicas;
        int updatedReplicas;
        String image;
        String version;
        String clusterIP;
        List<Integer> servicePorts = List.of();
        int endpointReady;
        int endpointServing;
        int endpointTotal;
        boolean deploymentAvailable;
        List<String> conditions = List.of();
        Map<String, String> labels = Map.of();

        WorkloadBuilder(String serviceName, String namespace) {
            this.serviceName = serviceName;
            this.namespace = namespace;
        }

        DiscoveredWorkload build() {
            return new DiscoveredWorkload(
                    serviceName,
                    deploymentName,
                    namespace != null ? namespace : "default",
                    desiredReplicas,
                    readyReplicas,
                    availableReplicas,
                    updatedReplicas,
                    image,
                    version,
                    clusterIP,
                    servicePorts,
                    endpointReady,
                    endpointServing,
                    endpointTotal,
                    deploymentAvailable,
                    conditions,
                    labels);
        }
    }
}
