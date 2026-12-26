package com.deepcommerce.adminbff.application.catalog;

import com.deepcommerce.adminbff.application.InfrastructureHealthService;
import com.deepcommerce.adminbff.application.ServiceRegistryService;
import com.deepcommerce.adminbff.application.catalog.ServiceDiscoverySnapshot.DiscoveredWorkload;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Merges the governed registry metadata with live workload discovery and health evidence.
 *
 * <p>In {@code static} mode (default for local H2/Compose) the catalog is backed by
 * {@code contracts/dependencies.yaml} and active Runtime actuator probes. In
 * {@code kubernetes} / {@code hybrid} mode Deployments, Services and EndpointSlices are
 * authoritative for deployment/replica state; if the Kubernetes API is unavailable the
 * catalog explicitly falls back to static health evidence and reports
 * {@code static-fallback}, never inventing healthy workloads.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ServiceCatalogService {

    private final ServiceRegistryService registryService;
    private final InfrastructureHealthService healthService;
    private final StaticServiceDiscoveryProvider staticProvider;
    private final KubernetesDiscoveryProvider kubernetesProvider;

    @Value("${ce.admin.service-registry.discovery.mode:static}")
    private String discoveryMode = "static";

    public String effectiveDiscoveryMode() {
        String value = discoveryMode == null ? "static" : discoveryMode.trim().toLowerCase(Locale.ROOT);
        if ("kubernetes".equals(value) || "hybrid".equals(value)) {
            return "kubernetes";
        }
        return "static";
    }

    public ServiceDiscoverySnapshot discoverySnapshot() {
        if (!"kubernetes".equals(effectiveDiscoveryMode())) {
            return staticProvider.discover();
        }
        if (!kubernetesProvider.isEnabled()) {
            return ServiceDiscoverySnapshot.unavailable("static-fallback",
                    "Kubernetes discovery is disabled (ce.admin.service-registry.kubernetes.enabled=false)",
                    kubernetesProvider.configuredNamespace());
        }
        ServiceDiscoverySnapshot snapshot = kubernetesProvider.discover();
        if (snapshot.available()) {
            return snapshot;
        }
        return ServiceDiscoverySnapshot.unavailable("static-fallback", snapshot.reason(), snapshot.namespace());
    }

    public List<Map<String, Object>> listCatalog() {
        return listCatalog(true);
    }

    public List<Map<String, Object>> listCatalog(boolean includeLegacy) {
        ServiceDiscoverySnapshot discovery = discoverySnapshot();
        Map<String, Object> staticHealth = needsStaticHealth(discovery)
                ? safeHealthSnapshot()
                : null;
        Map<String, Map<String, Object>> metaByAlias = metaByAlias();
        List<Map<String, Object>> entries = new ArrayList<>();
        Set<String> matchedWorkloadKeys = new LinkedHashSet<>();
        Set<String> registryAliases = new LinkedHashSet<>();

        for (Map<String, Object> meta : registryService.listServicesMeta()) {
            String name = stringValue(meta.get("name"));
            if (name.isEmpty()) continue;
            registryAliases.add(ServiceRegistryService.normalizeAlias(name));
            String k8sService = stringValue(meta.get("k8sService"));
            if (!k8sService.isEmpty()) {
                registryAliases.add(ServiceRegistryService.normalizeAlias(k8sService));
            }
            DiscoveredWorkload workload = resolveWorkload(meta, discovery);
            if (workload != null) {
                matchedWorkloadKeys.add(workloadKey(workload));
            }
            entries.add(buildEntry(meta, discovery, staticHealth, metaByAlias, workload));
        }

        // Registry dependency endpoints without metadata still belong in the catalog.
        for (String serviceName : registryService.listAllServices()) {
            String normalized = ServiceRegistryService.normalizeAlias(serviceName);
            if (registryAliases.contains(normalized)) continue;
            registryAliases.add(normalized);
            Map<String, Object> minimal = new LinkedHashMap<>();
            minimal.put("name", serviceName);
            minimal.put("displayName", serviceName);
            entries.add(buildEntry(minimal, discovery, staticHealth, metaByAlias, resolveWorkload(minimal, discovery)));
        }

        // K8s workloads that are not registered in dependencies.yaml remain visible as drift.
        if (isKubernetesAvailable(discovery)) {
            Set<String> seen = new LinkedHashSet<>();
            for (DiscoveredWorkload workload : discovery.workloads().values()) {
                String key = workloadKey(workload);
                if (!seen.add(key) || matchedWorkloadKeys.contains(key)) continue;
                String name = workload.serviceName() != null ? workload.serviceName() : workload.deploymentName();
                if (name == null || name.isBlank()) continue;
                if (registryAliases.contains(ServiceRegistryService.normalizeAlias(name))) continue;
                Map<String, Object> discovered = new LinkedHashMap<>();
                discovered.put("name", name);
                discovered.put("displayName", name);
                discovered.put("lifecycle", "active");
                discovered.put("registryMissing", true);
                discovered.put("category", "other");
                entries.add(buildEntry(discovered, discovery, null, metaByAlias, workload));
            }
        }

        entries.sort(Comparator.comparing(e -> String.valueOf(e.getOrDefault("name", ""))));
        if (!includeLegacy) {
            entries = entries.stream()
                    .filter(e -> !"legacy-retired".equalsIgnoreCase(String.valueOf(e.getOrDefault("lifecycle", ""))))
                    .toList();
        }
        return entries;
    }

    public Map<String, Object> summary() {
        List<Map<String, Object>> entries = listCatalog();
        ServiceDiscoverySnapshot discovery = discoverySnapshot();
        long up = 0, down = 0, degraded = 0, unknown = 0, deployed = 0;
        long notDeployed = 0, notMonitored = 0, embedded = 0, retired = 0, unregistered = 0;
        for (Map<String, Object> entry : entries) {
            String deploymentStatus = String.valueOf(entry.getOrDefault("deploymentStatus", "UNKNOWN")).toUpperCase(Locale.ROOT);
            String healthStatus = String.valueOf(entryHealthStatus(entry)).toUpperCase(Locale.ROOT);
            if (Boolean.TRUE.equals(entry.get("registryMissing"))) unregistered++;
            switch (deploymentStatus) {
                case "EMBEDDED" -> embedded++;
                case "RETIRED" -> retired++;
                case "NOT_DEPLOYED" -> notDeployed++;
                case "NOT_MONITORED" -> notMonitored++;
                case "DEPLOYED", "STATIC", "STATIC_FALLBACK" -> {
                    deployed++;
                    switch (healthStatus) {
                        case "UP" -> up++;
                        case "DEGRADED" -> degraded++;
                        case "DOWN" -> down++;
                        default -> unknown++;
                    }
                }
                default -> {
                    if (!"EMBEDDED".equals(healthStatus) && !"RETIRED".equals(healthStatus)
                            && !"NOT_DEPLOYED".equals(healthStatus) && !"NOT_MONITORED".equals(healthStatus)) {
                        unknown++;
                    }
                }
            }
        }

        long operationalTotal = entries.stream()
                .filter(e -> !"legacy-retired".equalsIgnoreCase(String.valueOf(e.getOrDefault("lifecycle", ""))))
                .count();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("total", operationalTotal);
        body.put("registryTotal", entries.size());
        body.put("archived", retired);
        body.put("up", up);
        body.put("down", down);
        body.put("degraded", degraded);
        body.put("unknown", unknown);
        body.put("deployed", deployed);
        body.put("notDeployed", notDeployed);
        body.put("notMonitored", notMonitored);
        body.put("embedded", embedded);
        body.put("retired", retired);
        body.put("unregisteredWorkloads", unregistered);
        body.put("healthSnapshotAvailable", discovery.available() || needsStaticHealth(discovery));
        body.put("discoverySource", discovery.source());
        body.put("discoveryAvailable", discovery.available());
        body.put("discoveryReason", discovery.reason());
        body.put("namespace", discovery.namespace());
        body.put("discoveryCheckedAt", discovery.checkedAt() != null ? discovery.checkedAt().toString() : null);
        body.put("lifecycleCounts", lifecycleCounts());
        long[] replicas = replicaTotals(discovery);
        body.put("readyReplicas", replicas[0]);
        body.put("desiredReplicas", replicas[1]);
        body.put("generatedAt", Instant.now().toString());
        return body;
    }

    public Map<String, Object> drift() {
        ServiceDiscoverySnapshot discovery = discoverySnapshot();
        List<Map<String, Object>> entries = listCatalog();
        boolean k8sAvailable = isKubernetesAvailable(discovery);
        List<String> matched = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        List<String> unregistered = new ArrayList<>();
        for (Map<String, Object> entry : entries) {
            String name = String.valueOf(entry.getOrDefault("name", ""));
            String deploymentStatus = String.valueOf(entry.getOrDefault("deploymentStatus", "")).toUpperCase(Locale.ROOT);
            if (Boolean.TRUE.equals(entry.get("registryMissing"))) {
                unregistered.add(name);
                continue;
            }
            if ("EMBEDDED".equals(deploymentStatus) || "RETIRED".equals(deploymentStatus)) continue;
            if ("DEPLOYED".equals(deploymentStatus)) {
                matched.add(name);
            } else if ("NOT_DEPLOYED".equals(deploymentStatus)
                    && "active".equalsIgnoreCase(String.valueOf(entry.get("lifecycle")))) {
                missing.add(name);
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("discoverySource", discovery.source());
        body.put("discoveryAvailable", discovery.available());
        body.put("discoveryReason", discovery.reason());
        body.put("namespace", discovery.namespace());
        body.put("checkedAt", discovery.checkedAt() != null ? discovery.checkedAt().toString() : null);
        body.put("source", "kubernetes".equals(discovery.source())
                ? "kubernetes:" + discovery.namespace()
                : discovery.source());
        body.put("driftApplicable", k8sAvailable);
        body.put("matched", matched);
        body.put("missingInKubernetes", missing);
        body.put("unregisteredWorkloads", unregistered);
        body.put("embeddedCount", entries.stream().filter(e -> "EMBEDDED".equals(e.get("deploymentStatus"))).count());
        body.put("retiredCount", entries.stream().filter(e -> "RETIRED".equals(e.get("deploymentStatus"))).count());
        body.put("driftDetected", k8sAvailable && (!missing.isEmpty() || !unregistered.isEmpty()));
        return body;
    }

    public Map<String, Object> detail(String serviceName) {
        Map<String, Object> detail = registryService.getServiceDetail(serviceName);
        Map<String, Object> entry = findEntry(serviceName);
        if (entry == null) {
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("name", serviceName);
            fallback.put("deploymentStatus", "UNKNOWN");
            fallback.put("discoverySource", discoverySnapshot().source());
            fallback.put("health", healthMap("UNKNOWN", "registry", "NOT_FOUND", Instant.now(), null, null));
            entry = fallback;
        }
        for (String key : List.of("displayName", "category", "ownerTeam", "version", "docsUrl", "description",
                "lifecycle", "runtime", "embeddedIn", "k8sService", "deploymentStatus", "discoverySource",
                "discoveryAvailable", "namespace", "expectedDeployment", "registryMissing", "metadataMissing",
                "health", "kubernetes", "readyReplicas", "desiredReplicas")) {
            if (entry.containsKey(key) && entry.get(key) != null) {
                detail.put(key, entry.get(key));
            }
        }
        Map<String, Object> meta = registryService.getServiceMeta(serviceName);
        if (meta != null) {
            detail.put("meta", meta);
        } else {
            detail.put("metaMissing", true);
        }
        filterOperationalRelations(detail);
        return detail;
    }

    @SuppressWarnings("unchecked")
    private void filterOperationalRelations(Map<String, Object> detail) {
        // Relation lists in the detail drawer show the current architecture only:
        // legacy-retired and embedded library entries are governed via their owning Runtime.
        Set<String> retiredAliases = registryService.listServicesMeta().stream()
                .filter(m -> {
                    String lifecycle = stringValue(m.get("lifecycle")).toLowerCase(Locale.ROOT);
                    return "legacy-retired".equals(lifecycle) || "embedded".equals(lifecycle);
                })
                .map(m -> ServiceRegistryService.normalizeAlias(stringValue(m.get("name"))))
                .collect(java.util.stream.Collectors.toSet());
        java.util.function.Predicate<Map<String, Object>> operational = dep -> {
            String caller = stringValue(dep.get("caller"));
            String callee = stringValue(dep.get("callee"));
            String subscriber = stringValue(dep.get("subscriber"));
            if (!caller.isEmpty() && retiredAliases.contains(ServiceRegistryService.normalizeAlias(caller))) return false;
            if (!callee.isEmpty() && retiredAliases.contains(ServiceRegistryService.normalizeAlias(callee))) return false;
            if (!subscriber.isEmpty() && retiredAliases.contains(ServiceRegistryService.normalizeAlias(subscriber))) return false;
            return true;
        };
        List<Map<String, Object>> incoming = detail.get("dependencies") instanceof List<?> raw
                ? ((List<Map<String, Object>>) raw).stream().filter(operational).toList()
                : List.of();
        List<Map<String, Object>> outgoing = detail.get("calls") instanceof List<?> raw
                ? ((List<Map<String, Object>>) raw).stream().filter(operational).toList()
                : List.of();
        detail.put("dependencies", incoming);
        detail.put("calls", outgoing);
        detail.put("incomingDependencies", incoming.size());
        detail.put("outgoingDependencies", outgoing.size());
        detail.put("interfaces", incoming.stream().map(d -> stringValue(d.get("interface")))
                .filter(v -> !v.isEmpty()).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new)));
        detail.put("events", incoming.stream().map(d -> stringValue(d.get("event")))
                .filter(v -> !v.isEmpty()).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new)));
        detail.put("callTypes", incoming.stream().map(d -> stringValue(d.get("type")))
                .filter(v -> !v.isEmpty()).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new)));
    }

    private Map<String, Object> findEntry(String serviceName) {
        if (serviceName == null || serviceName.isBlank()) return null;
        for (Map<String, Object> entry : listCatalog()) {
            String name = String.valueOf(entry.getOrDefault("name", ""));
            if (ServiceRegistryService.sameService(name, serviceName)
                    || name.equalsIgnoreCase(serviceName.trim())) {
                return entry;
            }
            Object k8sService = entry.get("k8sService");
            if (k8sService != null && ServiceRegistryService.sameService(String.valueOf(k8sService), serviceName)) {
                return entry;
            }
        }
        return null;
    }

    private Map<String, Object> buildEntry(Map<String, Object> meta,
                                           ServiceDiscoverySnapshot discovery,
                                           Map<String, Object> staticHealth,
                                           Map<String, Map<String, Object>> metaByAlias,
                                           DiscoveredWorkload workload) {
        String name = stringValue(meta.get("name"));
        String lifecycle = stringValue(meta.get("lifecycle"));
        if (lifecycle.isBlank()) lifecycle = "legacy-retired";
        lifecycle = lifecycle.toLowerCase(Locale.ROOT);

        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("name", name);
        for (String key : List.of("displayName", "category", "ownerTeam", "version", "docsUrl", "description",
                "lifecycle", "runtime", "embeddedIn", "k8sService")) {
            if (meta.containsKey(key) && meta.get(key) != null) entry.put(key, meta.get(key));
        }
        entry.put("lifecycle", lifecycle);
        entry.put("discoverySource", discovery.source());
        entry.put("discoveryAvailable", discovery.available());
        entry.put("namespace", discovery.namespace());
        if (Boolean.TRUE.equals(meta.get("registryMissing"))) {
            entry.put("registryMissing", true);
        }

        Instant checkedAt = discovery.checkedAt();
        if ("embedded".equals(lifecycle)) {
            entry.put("deploymentStatus", "EMBEDDED");
            entry.put("expectedDeployment", false);
            String parent = stringValue(meta.get("embeddedIn"));
            entry.put("health", embeddedHealth(parent, discovery, staticHealth, metaByAlias, checkedAt));
            entry.put("kubernetes", parentWorkloadView(parent, discovery));
        } else if ("legacy-retired".equals(lifecycle)) {
            entry.put("deploymentStatus", "RETIRED");
            entry.put("expectedDeployment", false);
            entry.put("health", healthMap("RETIRED", "registry", "LEGACY_RETIRED", checkedAt, null, null));
        } else if (isKubernetesAvailable(discovery)) {
            entry.put("expectedDeployment", true);
            if (workload != null) {
                entry.put("deploymentStatus", "DEPLOYED");
                entry.put("kubernetes", ServiceDiscoverySnapshot.toView(workload));
                entry.put("readyReplicas", Math.max(workload.readyReplicas(), workload.endpointReady()));
                entry.put("desiredReplicas", workload.desiredReplicas());
                entry.put("health", kubernetesHealth(workload, checkedAt));
            } else {
                entry.put("deploymentStatus", "NOT_DEPLOYED");
                entry.put("health", healthMap("NOT_DEPLOYED", "kubernetes", "NO_KUBERNETES_WORKLOAD", checkedAt, null, null));
                entry.put("readyReplicas", 0);
                entry.put("desiredReplicas", 0);
            }
        } else {
            // static or static-fallback: use configured active endpoint probes, never invent K8s state.
            Map<String, Object> probe = staticProbeFor(staticHealth, meta);
            String status = String.valueOf(probe.getOrDefault("status", "UNKNOWN")).toUpperCase(Locale.ROOT);
            boolean probeMissing = "UNKNOWN".equals(status) && "registry".equals(String.valueOf(probe.get("source")));
            entry.put("health", probe);
            if ("conditional".equals(lifecycle) && probeMissing) {
                entry.put("deploymentStatus", "NOT_MONITORED");
                entry.put("expectedDeployment", false);
                entry.put("health", healthMap("NOT_MONITORED", "registry", "NO_HEALTH_PROBE_REGISTERED", checkedAt, null, null));
            } else if ("active".equals(lifecycle)) {
                entry.put("expectedDeployment", true);
                entry.put("deploymentStatus", "static".equals(discovery.source()) ? "STATIC" : "STATIC_FALLBACK");
            } else {
                entry.put("expectedDeployment", true);
                entry.put("deploymentStatus", "STATIC");
            }
            entry.put("kubernetes", null);
        }
        return entry;
    }

    private Map<String, Object> embeddedHealth(String parent, ServiceDiscoverySnapshot discovery,
                                               Map<String, Object> staticHealth,
                                               Map<String, Map<String, Object>> metaByAlias,
                                               Instant checkedAt) {
        Map<String, Object> health = healthMap("EMBEDDED", "embedded:" + parent,
                "EMBEDDED_IN_RUNTIME", checkedAt, null, null);
        health.put("embeddedIn", parent);
        if (parent.isEmpty()) return health;
        Map<String, Object> parentMeta = metaByAlias.get(ServiceRegistryService.normalizeAlias(parent));
        String parentStatus;
        if (isKubernetesAvailable(discovery)) {
            DiscoveredWorkload parentWorkload = parentMeta != null
                    ? resolveWorkload(parentMeta, discovery)
                    : discovery.findWorkload(parent);
            parentStatus = parentWorkload == null ? "NOT_DEPLOYED"
                    : String.valueOf(kubernetesHealth(parentWorkload, checkedAt).get("status"));
        } else {
            parentStatus = parentMeta != null
                    ? String.valueOf(staticProbeFor(staticHealth, parentMeta).getOrDefault("status", "UNKNOWN"))
                    : "UNKNOWN";
        }
        health.put("runtimeStatus", parentStatus);
        return health;
    }

    private Map<String, Object> parentWorkloadView(String parent, ServiceDiscoverySnapshot discovery) {
        if (!isKubernetesAvailable(discovery) || parent.isEmpty()) return null;
        DiscoveredWorkload workload = discovery.findWorkload(parent);
        return workload == null ? null : ServiceDiscoverySnapshot.toView(workload);
    }

    private Map<String, Object> kubernetesHealth(DiscoveredWorkload workload, Instant checkedAt) {
        int desired = Math.max(workload.desiredReplicas(), 0);
        int ready = Math.max(workload.readyReplicas(), workload.endpointReady());
        String status;
        String reason;
        if (ready <= 0) {
            status = "DOWN";
            reason = "NO_READY_REPLICAS";
        } else if (desired > 0 && ready < desired) {
            status = "DEGRADED";
            reason = "PARTIAL_READY_REPLICAS";
        } else if (!workload.deploymentAvailable()) {
            status = "DEGRADED";
            reason = "DEPLOYMENT_NOT_AVAILABLE";
        } else {
            status = "UP";
            reason = "READY";
        }
        Map<String, Object> health = healthMap(status, "kubernetes", reason, checkedAt, null, null);
        health.put("desiredReplicas", desired);
        health.put("readyReplicas", ready);
        health.put("endpointReady", workload.endpointReady());
        health.put("endpointServing", workload.endpointServing());
        health.put("endpointTotal", workload.endpointTotal());
        if (!workload.conditions().isEmpty()) {
            health.put("detail", String.join("; ", workload.conditions()));
        }
        return health;
    }

    private Map<String, Object> staticProbeFor(Map<String, Object> snapshot, Map<String, Object> meta) {
        String name = stringValue(meta.get("name"));
        String k8sService = stringValue(meta.get("k8sService"));
        if (snapshot != null) {
            for (Map.Entry<String, Object> entry : snapshot.entrySet()) {
                if ("database".equals(entry.getKey()) || "rabbitmq".equals(entry.getKey())
                        || "redis".equals(entry.getKey())) continue;
                if (!(entry.getValue() instanceof Map<?, ?> value)) continue;
                String key = entry.getKey();
                if (ServiceRegistryService.sameService(key, name)
                        || (!k8sService.isEmpty() && ServiceRegistryService.sameService(key, k8sService))) {
                    Map<String, Object> copied = new LinkedHashMap<>();
                    value.forEach((k, v) -> copied.put(String.valueOf(k), v));
                    return copied;
                }
            }
        }
        return healthMap("UNKNOWN", "registry", "NO_HEALTH_PROBE_REGISTERED", Instant.now(), null, null);
    }

    private static Map<String, Object> healthMap(String status, String source, String reason, Instant checkedAt,
                                                 Integer responseTimeMs, String detail) {
        Map<String, Object> health = new LinkedHashMap<>();
        health.put("status", status);
        health.put("source", source);
        health.put("reason", reason);
        health.put("checkedAt", (checkedAt != null ? checkedAt : Instant.now()).toString());
        health.put("responseTimeMs", responseTimeMs);
        if (detail != null) health.put("detail", detail);
        return health;
    }

    private Map<String, Object> safeHealthSnapshot() {
        try {
            return healthService.probeAll();
        } catch (RuntimeException e) {
            log.debug("Service catalog health probe failed: {}", e.getMessage());
            return Map.of();
        }
    }

    private boolean needsStaticHealth(ServiceDiscoverySnapshot discovery) {
        return "static".equals(discovery.source()) || !discovery.available();
    }

    private static boolean isKubernetesAvailable(ServiceDiscoverySnapshot snapshot) {
        return snapshot != null && "kubernetes".equals(snapshot.source()) && snapshot.available();
    }

    private DiscoveredWorkload resolveWorkload(Map<String, Object> meta, ServiceDiscoverySnapshot discovery) {
        if (!isKubernetesAvailable(discovery)) return null;
        String k8sService = stringValue(meta.get("k8sService"));
        if (!k8sService.isEmpty()) {
            DiscoveredWorkload direct = discovery.findWorkload(k8sService);
            if (direct != null) return direct;
        }
        String name = stringValue(meta.get("name"));
        if (name.isEmpty()) return null;
        DiscoveredWorkload workload = discovery.findWorkload(name);
        if (workload != null) return workload;
        for (String suffix : List.of("-api", "-service")) {
            workload = discovery.findWorkload(name + suffix);
            if (workload != null) return workload;
        }
        return null;
    }

    private static String workloadKey(DiscoveredWorkload workload) {
        if (workload.serviceName() != null && !workload.serviceName().isBlank()) return workload.serviceName();
        return workload.deploymentName() == null ? "" : workload.deploymentName();
    }

    private Map<String, Map<String, Object>> metaByAlias() {
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        for (Map<String, Object> meta : registryService.listServicesMeta()) {
            String name = stringValue(meta.get("name"));
            if (!name.isEmpty()) {
                result.putIfAbsent(ServiceRegistryService.normalizeAlias(name), meta);
            }
        }
        return result;
    }

    private String entryHealthStatus(Map<String, Object> entry) {
        Object health = entry.get("health");
        if (health instanceof Map<?, ?> map) {
            Object status = map.get("status");
            return status == null ? "UNKNOWN" : String.valueOf(status);
        }
        return "UNKNOWN";
    }

    private Map<String, Long> lifecycleCounts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Map<String, Object> meta : registryService.listServicesMeta()) {
            String lifecycle = stringValue(meta.get("lifecycle"));
            if (lifecycle.isBlank()) lifecycle = "legacy-retired";
            counts.merge(lifecycle.toLowerCase(Locale.ROOT), 1L, Long::sum);
        }
        return counts;
    }

    private long[] replicaTotals(ServiceDiscoverySnapshot discovery) {
        if (!isKubernetesAvailable(discovery)) return new long[]{0, 0};
        Set<String> seen = new LinkedHashSet<>();
        long ready = 0, desired = 0;
        for (DiscoveredWorkload workload : discovery.workloads().values()) {
            if (!seen.add(workloadKey(workload))) continue;
            ready += Math.max(workload.readyReplicas(), workload.endpointReady());
            desired += Math.max(workload.desiredReplicas(), 0);
        }
        return new long[]{ready, desired};
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
