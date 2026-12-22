package com.deepcommerce.adminbff.application.catalog;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable snapshot of live workload discovery. Kubernetes mode fills workloads from
 * Deployments/Services/EndpointSlices; static mode leaves workloads empty and uses the
 * configured actuator endpoints in {@code InfrastructureHealthService}.
 */
public record ServiceDiscoverySnapshot(
        String source,
        boolean available,
        String reason,
        String namespace,
        Instant checkedAt,
        Map<String, DiscoveredWorkload> workloads) {

    public static ServiceDiscoverySnapshot staticSnapshot() {
        return new ServiceDiscoverySnapshot("static", true, null, null, Instant.now(), Map.of());
    }

    public static ServiceDiscoverySnapshot unavailable(String source, String reason, String namespace) {
        return new ServiceDiscoverySnapshot(source, false, reason, namespace, Instant.now(), Map.of());
    }

    public DiscoveredWorkload findWorkload(String name) {
        if (name == null || name.isBlank() || workloads.isEmpty()) {
            return null;
        }
        String trimmed = name.trim();
        DiscoveredWorkload direct = workloads.get(trimmed);
        if (direct != null) {
            return direct;
        }
        for (DiscoveredWorkload workload : workloads.values()) {
            if (trimmed.equals(workload.serviceName()) || trimmed.equals(workload.deploymentName())) {
                return workload;
            }
        }
        return null;
    }

    public record DiscoveredWorkload(
            String serviceName,
            String deploymentName,
            String namespace,
            int desiredReplicas,
            int readyReplicas,
            int availableReplicas,
            int updatedReplicas,
            String image,
            String version,
            String clusterIP,
            List<Integer> servicePorts,
            int endpointReady,
            int endpointServing,
            int endpointTotal,
            boolean deploymentAvailable,
            List<String> conditions,
            Map<String, String> labels) {
    }

    public static Map<String, Object> toView(DiscoveredWorkload workload) {
        if (workload == null) {
            return null;
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("serviceName", workload.serviceName());
        view.put("deploymentName", workload.deploymentName());
        view.put("namespace", workload.namespace());
        view.put("desiredReplicas", workload.desiredReplicas());
        view.put("readyReplicas", workload.readyReplicas());
        view.put("availableReplicas", workload.availableReplicas());
        view.put("updatedReplicas", workload.updatedReplicas());
        view.put("image", workload.image());
        view.put("version", workload.version());
        view.put("clusterIP", workload.clusterIP());
        view.put("servicePorts", workload.servicePorts());
        view.put("endpointReady", workload.endpointReady());
        view.put("endpointServing", workload.endpointServing());
        view.put("endpointTotal", workload.endpointTotal());
        view.put("deploymentAvailable", workload.deploymentAvailable());
        view.put("conditions", workload.conditions());
        view.put("labels", workload.labels());
        return view;
    }
}
