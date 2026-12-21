package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.InfrastructureHealthService;
import com.deepcommerce.adminbff.application.ServiceRegistryService;
import com.deepcommerce.adminbff.application.ScopedCallMetrics;
import com.deepcommerce.adminbff.application.ScopedReconciliation;
import com.deepcommerce.adminbff.infrastructure.client.SagaInstanceAdminClient;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

/**
 * Observability Center (AV) API controller.
 * Provides metrics, logs, topology, adapter status, and reconciliation data.
 */
@Slf4j
@RestController
@RequestMapping("/admin/api/v1/av")
@RequiredArgsConstructor
public class AvController {

    private final MeterRegistry meterRegistry;
    private final InfrastructureHealthService infrastructureHealthService;
    private final ServiceRegistryService serviceRegistryService;
    private final SagaInstanceAdminClient sagaInstanceAdminClient;
    private final Optional<ScopedCallMetrics> callMetrics;
    private final Optional<ScopedReconciliation> reconciliation;


    // ========== Metrics ==========

    @GetMapping("/metrics")
    public Result<Map<String, Object>> metrics() {
        Map<String, Object> metrics = new LinkedHashMap<>();

        // Micrometer counters
        metrics.put("totalOrders24h", (long) counterValue("commerce.orders.created"));
        metrics.put("totalPayments24h", (long) counterValue("commerce.payments.success"));
        metrics.put("paymentSuccessRate", calcPaymentSuccessRate());
        metrics.put("activeSagaInstances", countActiveSagas());
        metrics.put("openCareTickets", 0L); // Placeholder until care-service metrics exposed
        ScopedReconciliation.addKpi(metrics, reconciliation);
        metrics.put("pendingApprovals", 0L); // Placeholder

        // Infrastructure summary
        Map<String, Object> infra = infrastructureHealthService.probeAll();
        long downServices = infra.values().stream()
                .filter(v -> v instanceof Map)
                .map(v -> (Map<?, ?>) v)
                .filter(m -> "DOWN".equals(m.get("status")))
                .count();
        metrics.put("downServices", downServices);
        metrics.put("totalServices", infra.size() - 3); // exclude db, rabbitmq, redis

        return Result.ok(metrics, TraceContext.getOrCreate());
    }

    // ========== Logs ==========

    @GetMapping("/logs")
    public Result<PageResult<Map<String, Object>>> logs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        var store = callMetrics.orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        var rows = store.logs(null, page, size);
        var entries = rows.getData().stream().map(row -> Map.<String, Object>of(
                "timestamp", row.get("createdAt"), "service", row.get("adapterVendor"),
                "level", "SUCCESS".equals(row.get("status")) ? "INFO" : "ERROR",
                "message", "[POST] " + row.get("adapterType") + " -> " + row.get("status"))).toList();
        return Result.ok(new PageResult<>(entries, rows.getTotal(), page, size, rows.getHasNext()), TraceContext.getOrCreate());
    }

    // ========== Topology ==========

    @GetMapping("/topology")
    public Result<Map<String, Object>> topology() {
        Map<String, Object> result = new LinkedHashMap<>();

        // Nodes from infrastructure health + service registry
        List<Map<String, Object>> nodes = new ArrayList<>();
        List<Map<String, Object>> edges = new ArrayList<>();

        Map<String, Object> health = infrastructureHealthService.probeAll();
        List<String> serviceNames = infrastructureHealthService.listServiceNames();

        // Core runtimes
        Map<String, String> runtimeServices = Map.of(
                "commerce-runtime", "runtime",
                "payment-runtime", "runtime",
                "integration-runtime", "runtime",
                "management-runtime", "runtime"
        );

        Set<String> added = new HashSet<>();
        int idx = 0;
        for (String svc : serviceNames) {
            if (svc.equals("admin-bff-service")) continue;
            String type = runtimeServices.getOrDefault(svc,
                    svc.contains("adapter") ? "adapter" :
                            svc.contains("-db") || svc.contains("mysql") || svc.contains("mq") || svc.contains("redis") ? "db" : "service");

            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", svc);
            node.put("label", svc.replace("-service", ""));
            node.put("type", type);

            @SuppressWarnings("unchecked")
            Map<String, Object> svcHealth = health.get(svc) instanceof Map ? (Map<String, Object>) health.get(svc) : null;
            String status = svcHealth != null ? String.valueOf(svcHealth.getOrDefault("status", "UNKNOWN")) : "UNKNOWN";
            node.put("status", "UP".equals(status) ? "healthy" : "DOWN".equals(status) ? "down" : "degraded");
            node.put("responseTimeMs", svcHealth != null ? svcHealth.getOrDefault("responseTimeMs", 0) : 0);
            nodes.add(node);
            added.add(svc);
            idx++;
        }

        // Edges from dependencies.yaml
        try {
            List<Map<String, Object>> deps = serviceRegistryService.listDependencies();
            for (Map<String, Object> dep : deps) {
                String caller = String.valueOf(dep.getOrDefault("caller", ""));
                String callee = String.valueOf(dep.getOrDefault("callee", ""));
                String type = String.valueOf(dep.getOrDefault("type", "sync-query"));
                if (!caller.isEmpty() && !callee.isEmpty() && added.contains(caller + "-service") && added.contains(callee + "-service")) {
                    Map<String, Object> edge = new LinkedHashMap<>();
                    edge.put("from", caller + "-service");
                    edge.put("to", callee + "-service");
                    edge.put("label", type);
                    edges.add(edge);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to build topology edges: {}", e.getMessage());
        }

        result.put("nodes", nodes);
        result.put("edges", edges);
        return Result.ok(result, TraceContext.getOrCreate());
    }

    // ========== Adapters ==========

    @GetMapping("/adapters")
    public Result<List<Map<String, Object>>> adapters() {
        List<Map<String, Object>> adapters = new ArrayList<>();
        Map<String, Object> health = infrastructureHealthService.probeAll();

        List<String> adapterNames = infrastructureHealthService.listServiceNames().stream()
                .filter(s -> s.contains("adapter"))
                .toList();

        int idx = 1;
        for (String name : adapterNames) {
            @SuppressWarnings("unchecked")
            Map<String, Object> svcHealth = health.get(name) instanceof Map ? (Map<String, Object>) health.get(name) : null;
            String status = svcHealth != null ? String.valueOf(svcHealth.getOrDefault("status", "UNKNOWN")) : "UNKNOWN";

            Map<String, Object> adapter = new LinkedHashMap<>();
            adapter.put("id", "AD-" + String.format("%03d", idx++));
            adapter.put("name", name.replace("-service", ""));
            adapter.put("type", inferAdapterType(name));
            adapter.put("status", "UP".equals(status) ? "connected" : "DOWN".equals(status) ? "disconnected" : "degraded");
            adapter.put("version", "1.0.0"); // Version not available from health probe
            adapter.put("lastPing", svcHealth != null ? svcHealth.getOrDefault("responseTimeMs", 0) + "ms" : "-");
            adapters.add(adapter);
        }

        return Result.ok(adapters, TraceContext.getOrCreate());
    }

    // ========== Helpers ==========

    private double counterValue(String name) {
        try {
            Counter counter = meterRegistry.find(name).counter();
            return counter != null ? counter.count() : 0.0;
        } catch (Exception e) {
            return 0.0;
        }
    }

    private int calcPaymentSuccessRate() {
        double success = counterValue("commerce.payments.success");
        double failed = counterValue("commerce.payments.failed");
        double total = success + failed;
        return total > 0 ? (int) Math.round((success / total) * 100) : 100;
    }

    private long countActiveSagas() {
        try {
            return sagaInstanceAdminClient.listSagaInstances(0, 1000, "RUNNING").size();
        } catch (Exception e) {
            return 0;
        }
    }

    private String inferAdapterType(String name) {
        if (name.contains("oms")) return "OMS";
        if (name.contains("pay")) return "Payment";
        if (name.contains("logi")) return "Logistics";
        if (name.contains("crm")) return "CRM";
        if (name.contains("fapiao")) return "Fapiao";
        if (name.contains("addr")) return "Address";
        if (name.contains("map")) return "Map";
        if (name.contains("sap")) return "SAP";
        if (name.contains("tmall")) return "Tmall";
        if (name.contains("swse")) return "SWSE";
        if (name.contains("rwf")) return "RWF";
        return "Generic";
    }
}
