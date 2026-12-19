package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.InfrastructureHealthService;
import com.deepcommerce.adminbff.application.ServiceRegistryService;
import com.deepcommerce.adminbff.domain.adapter.CallLog;
import com.deepcommerce.adminbff.domain.adapter.CallLogRepository;
import com.deepcommerce.adminbff.domain.recon.ReconciliationRecord;
import com.deepcommerce.adminbff.domain.recon.ReconciliationRecordRepository;
import com.deepcommerce.adminbff.infrastructure.client.SagaInstanceAdminClient;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Observability Center (AV) API controller.
 * Provides traces, metrics, logs, topology, adapter status, and reconciliation data.
 */
@Slf4j
@RestController
@RequestMapping("/admin/api/v1/av")
@RequiredArgsConstructor
@RequirePermission("av:view")
public class AvController {

    private final MeterRegistry meterRegistry;
    private final InfrastructureHealthService infrastructureHealthService;
    private final ServiceRegistryService serviceRegistryService;
    private final SagaInstanceAdminClient sagaInstanceAdminClient;
    private final CallLogRepository callLogRepository;
    private final ReconciliationRecordRepository reconciliationRecordRepository;

    private static final DateTimeFormatter DTF = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // ========== Traces ==========

    @GetMapping("/traces")
    public Result<PageResult<Map<String, Object>>> traces(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        List<Map<String, Object>> traces = new ArrayList<>();
        try {
            var sagas = sagaInstanceAdminClient.listSagaInstances(page, size, null);
            for (var saga : sagas) {
                String traceId = saga.getOrderNo() != null && !saga.getOrderNo().isEmpty()
                        ? saga.getOrderNo()
                        : "saga-" + saga.getId();
                // Root span
                Map<String, Object> root = new LinkedHashMap<>();
                root.put("traceId", traceId);
                root.put("spanId", "root-" + saga.getId());
                root.put("parentId", null);
                root.put("service", "saga-orchestrator");
                root.put("operation", saga.getSagaType());
                root.put("status", mapSagaStatus(saga.getStatus()));
                root.put("startOffset", 0);
                root.put("duration", 100);
                root.put("timestamp", saga.getCreatedAt());
                traces.add(root);

                // Child span from current step
                if (saga.getCurrentStep() != null && !saga.getCurrentStep().isEmpty()) {
                    Map<String, Object> span = new LinkedHashMap<>();
                    span.put("traceId", traceId);
                    span.put("spanId", "step-" + saga.getId() + "-" + saga.getCurrentStepIndex());
                    span.put("parentId", "root-" + saga.getId());
                    span.put("service", "saga-orchestrator");
                    span.put("operation", saga.getCurrentStep());
                    span.put("status", mapSagaStatus(saga.getStatus()));
                    span.put("startOffset", saga.getCurrentStepIndex() * 50);
                    span.put("duration", 50);
                    span.put("timestamp", saga.getUpdatedAt());
                    traces.add(span);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to fetch saga traces: {}", e.getMessage());
        }

        // Fallback: enrich with call logs if no sagas
        if (traces.isEmpty()) {
            List<CallLog> logs = callLogRepository.findTop50ByOrderByCreatedAtDesc();
            int idx = 0;
            for (CallLog cl : logs) {
                Map<String, Object> span = new LinkedHashMap<>();
                span.put("traceId", cl.getRequestId() != null ? cl.getRequestId() : "call-" + cl.getId());
                span.put("spanId", "call-" + cl.getId());
                span.put("parentId", null);
                span.put("service", cl.getAdapterVendor());
                span.put("operation", cl.getMethod());
                span.put("status", "SUCCESS".equalsIgnoreCase(cl.getStatus()) ? "ok" : "error");
                span.put("startOffset", idx * 20);
                span.put("duration", cl.getDurationMs() != null ? cl.getDurationMs() : 30);
                span.put("timestamp", cl.getCreatedAt() != null ? cl.getCreatedAt().format(DTF) : null);
                traces.add(span);
                idx++;
            }
        }

        return Result.ok(paginate(traces, page, size), TraceContext.getOrCreate());
    }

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
        metrics.put("discrepancyRecords", reconciliationRecordRepository.countByStatus("DISCREPANCY"));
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
        List<Map<String, Object>> logEntries = new ArrayList<>();

        List<CallLog> callLogs = callLogRepository.findTop50ByOrderByCreatedAtDesc();
        for (CallLog cl : callLogs) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("timestamp", cl.getCreatedAt() != null ? cl.getCreatedAt().format(DTF) : null);
            entry.put("level", "SUCCESS".equalsIgnoreCase(cl.getStatus()) ? "INFO" : "ERROR");
            entry.put("service", cl.getAdapterVendor());
            entry.put("message", String.format("[%s] %s -> %s", cl.getMethod(), cl.getAdapterType(), cl.getStatus()));
            logEntries.add(entry);
        }

        return Result.ok(paginate(logEntries, page, size), TraceContext.getOrCreate());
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

    // ========== Reconciliation ==========

    @GetMapping("/reconciliation")
    public Result<PageResult<Map<String, Object>>> reconciliation(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        List<ReconciliationRecord> records = reconciliationRecordRepository.findByOrderByCreatedAtDesc();
        List<Map<String, Object>> rows = records.stream().map(r -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", r.getReconciliationNo());
            row.put("source", r.getAdapterVendor() != null ? r.getAdapterVendor() : "platform");
            row.put("target", r.getChannel() != null ? r.getChannel() : "-");
            row.put("status", mapReconStatus(r.getStatus()));
            row.put("diffCount", r.getDiffAmount() != null && r.getDiffAmount().compareTo(java.math.BigDecimal.ZERO) != 0 ? 1 : 0);
            row.put("lastRun", r.getCreatedAt() != null ? r.getCreatedAt().format(DTF) : "-");
            return row;
        }).toList();
        return Result.ok(paginate(rows, page, size), TraceContext.getOrCreate());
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

    private String mapSagaStatus(String status) {
        return switch (status != null ? status.toUpperCase() : "") {
            case "COMPLETED" -> "ok";
            case "FAILED", "COMPENSATING" -> "error";
            default -> "retry";
        };
    }

    private String mapReconStatus(String status) {
        return switch (status != null ? status.toUpperCase() : "") {
            case "MATCHED" -> "matched";
            case "PENDING" -> "pending";
            case "DISCREPANCY" -> "mismatch";
            default -> "missing";
        };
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

    private <T> PageResult<T> paginate(List<T> list, int page, int size) {
        int from = page * size;
        int to = Math.min(from + size, list.size());
        List<T> data = from < list.size() ? list.subList(from, to) : List.of();
        return new PageResult<>(data, list.size(), page, size, (long) to < list.size());
    }
}
