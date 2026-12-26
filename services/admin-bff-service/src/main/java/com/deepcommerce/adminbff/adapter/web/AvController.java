package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.InfrastructureHealthService;
import com.deepcommerce.adminbff.application.ServiceRegistryService;
import com.deepcommerce.adminbff.domain.adapter.CallLog;
import com.deepcommerce.adminbff.domain.adapter.CallLogRepository;
import com.deepcommerce.adminbff.infrastructure.client.ApprovalAdminClient;
import com.deepcommerce.adminbff.infrastructure.client.MasterDataProjectionClient;
import com.deepcommerce.adminbff.infrastructure.client.ReconciliationRuntimeClient;
import com.deepcommerce.adminbff.infrastructure.client.SagaInstanceAdminClient;
import com.deepcommerce.adminbff.infrastructure.client.TraceRuntimeClient;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Observability Center (AV) API controller.
 * Provides tenant-scoped real transaction traces, health topology, adapter probes, and
 * Payment Runtime reconciliation records. Legacy synthetic span derivation has been removed.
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
    private final CallLogRepository callLogRepository;
    private final TraceRuntimeClient traceRuntimeClient;
    private final ReconciliationRuntimeClient reconciliationRuntimeClient;
    private final SagaInstanceAdminClient sagaInstanceAdminClient;
    private final ApprovalAdminClient approvalAdminClient;
    private final MasterDataProjectionClient masterDataProjectionClient;

    private static final DateTimeFormatter DTF = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // ========== Traces (real transaction trace events via Commerce Runtime) ==========

    @GetMapping("/traces")
    public Result<PageResult<Map<String, Object>>> traces(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "200") int size) {
        int safeSize = Math.min(Math.max(size, 1), 500);
        List<Map<String, Object>> events = traceRuntimeClient.recent(Math.min(500, Math.max(safeSize * (page + 1), 200)));
        if (events == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Commerce Runtime transaction trace API is unavailable");
        }
        return Result.ok(paginate(events, Math.max(page, 0), safeSize), TraceContext.getOrCreate());
    }

    // ========== Metrics ==========

    @GetMapping("/metrics")
    public Result<Map<String, Object>> metrics() {
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("totalOrders24h", (long) counterValue("commerce.orders.created"));
        metrics.put("totalPayments24h", (long) counterValue("commerce.payments.success"));
        metrics.put("paymentSuccessRate", calcPaymentSuccessRate());
        metrics.put("activeSagaInstances", countActiveSagas());

        Long openCareTickets = null;
        try {
            List<Map<String, Object>> tickets = masterDataProjectionClient.items("care-tickets");
            if (tickets != null) {
                openCareTickets = tickets.stream()
                    .filter(t -> "Open".equalsIgnoreCase(String.valueOf(t.get("status"))))
                    .count();
            }
        } catch (Exception e) {
            log.debug("Care ticket metrics unavailable: {}", e.getMessage());
        }
        metrics.put("openCareTickets", openCareTickets);

        Long pendingApprovals = null;
        try {
            pendingApprovals = approvalAdminClient.listApprovals(0, 1000, null).stream()
                .filter(a -> {
                    String s = a.getStatus() == null ? "" : a.getStatus().toUpperCase(Locale.ROOT);
                    return "PENDING".equals(s) || "OPS_REVIEW".equals(s) || "FIN_REVIEW".equals(s);
                }).count();
        } catch (Exception e) {
            log.debug("Approval metrics unavailable: {}", e.getMessage());
        }
        metrics.put("pendingApprovals", pendingApprovals);

        Long discrepancyRecords = null;
        try {
            Map<String, Object> summary = reconciliationRuntimeClient.summary();
            if (summary != null && summary.get("counts") instanceof Map<?, ?> counts) {
                Object discrepancy = counts.get("DISCREPANCY");
                discrepancyRecords = discrepancy instanceof Number n ? n.longValue() : 0L;
            }
        } catch (Exception e) {
            log.debug("Reconciliation metrics unavailable: {}", e.getMessage());
        }
        metrics.put("discrepancyRecords", discrepancyRecords);

        Map<String, Object> infra = infrastructureHealthService.probeAll();
        long downServices = infra.entrySet().stream()
            .filter(e -> !Set.of("database", "rabbitmq", "redis").contains(e.getKey()))
            .filter(e -> e.getValue() instanceof Map<?, ?> m && "DOWN".equals(m.get("status")))
            .count();
        metrics.put("downServices", downServices);
        metrics.put("totalServices", Math.max(0, infra.size() - 3));
        return Result.ok(metrics, TraceContext.getOrCreate());
    }

    // ========== Logs (legacy call logs; retained for compatibility) ==========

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
        return Result.ok(paginate(logEntries, Math.max(page, 0), Math.max(1, size)), TraceContext.getOrCreate());
    }

    // ========== Topology ==========

    @GetMapping("/topology")
    public Result<Map<String, Object>> topology() {
        Map<String, Object> result = new LinkedHashMap<>();
        List<Map<String, Object>> nodes = new ArrayList<>();
        List<Map<String, Object>> edges = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        Map<String, Object> health = infrastructureHealthService.probeAll();
        List<String> serviceNames = infrastructureHealthService.listServiceNames();

        Map<String, Map<String, Object>> metaByNormalizedName = new HashMap<>();
        try {
            for (Map<String, Object> meta : serviceRegistryService.listServicesMeta()) {
                Object name = meta.get("name");
                if (name != null) metaByNormalizedName.put(normalizeServiceName(String.valueOf(name)), meta);
            }
        } catch (Exception e) {
            warnings.add("Service registry metadata is unavailable: " + e.getMessage());
            log.warn("Failed to load service registry metadata: {}", e.getMessage());
        }

        Set<String> runtimeServices = Set.of(
            "commerce-runtime", "payment-runtime", "integration-runtime", "management-runtime"
        );
        Set<String> added = new LinkedHashSet<>();
        Map<String, String> aliasToNodeId = new HashMap<>();

        for (String svc : serviceNames) {
            Map<String, Object> meta = metaByNormalizedName.getOrDefault(normalizeServiceName(svc), Map.of());
            String category = meta.get("category") == null ? "" : String.valueOf(meta.get("category"));
            String type = nodeType(svc, category, runtimeServices);
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", svc);
            node.put("label", meta.get("displayName") != null && !String.valueOf(meta.get("displayName")).isBlank()
                ? String.valueOf(meta.get("displayName")) : svc.replace("-service", ""));
            node.put("type", type);
            node.put("rawType", category.isBlank() ? svc : category);
            node.put("category", category);
            Object healthEntry = health.get(svc);
            Map<?, ?> svcHealth = healthEntry instanceof Map<?, ?> m ? m : null;
            Object statusRaw = svcHealth != null ? svcHealth.get("status") : null;
            String rawStatus = statusRaw != null ? String.valueOf(statusRaw) : "UNKNOWN";
            node.put("status", mapHealthStatus(rawStatus));
            node.put("rawStatus", rawStatus);
            node.put("responseTimeMs", svcHealth != null && svcHealth.get("responseTimeMs") != null ? svcHealth.get("responseTimeMs") : 0);
            if (svcHealth != null) {
                node.put("probeSource", svcHealth.get("source"));
                node.put("reason", svcHealth.get("reason"));
                node.put("detail", svcHealth.get("detail"));
                node.put("checkedAt", svcHealth.get("checkedAt"));
            }
            if (meta.get("ownerTeam") != null) node.put("ownerTeam", meta.get("ownerTeam"));
            if (meta.get("version") != null) node.put("version", meta.get("version"));
            if (meta.get("docsUrl") != null) node.put("docsUrl", meta.get("docsUrl"));
            if (meta.get("description") != null) node.put("description", meta.get("description"));
            nodes.add(node);
            added.add(svc);
            aliasToNodeId.put(svc, svc);
            aliasToNodeId.put(normalizeServiceName(svc), svc);
        }

        boolean eventBusAdded = false;
        Set<String> dedupeEdges = new HashSet<>();
        try {
            List<Map<String, Object>> deps = serviceRegistryService.listDependencies();
            for (Map<String, Object> dep : deps) {
                String type = String.valueOf(dep.getOrDefault("type", "sync-query"));
                Object subscriber = dep.get("subscriber");
                if (subscriber != null) {
                    String from = resolveNodeId(String.valueOf(subscriber), aliasToNodeId);
                    if (from == null) continue;
                    if (!eventBusAdded) {
                        Map<String, Object> bus = new LinkedHashMap<>();
                        bus.put("id", "domain-events");
                        bus.put("label", "Domain Events");
                        bus.put("type", "other");
                        bus.put("rawType", "event-bus");
                        bus.put("category", "eventing");
                        bus.put("status", "unknown");
                        bus.put("rawStatus", "LOGICAL");
                        nodes.add(bus);
                        added.add("domain-events");
                        eventBusAdded = true;
                    }
                    String label = dep.get("event") != null ? String.valueOf(dep.get("event")) : "event-subscription";
                    addEdge(edges, dedupeEdges, from, "domain-events", label);
                    continue;
                }
                Object caller = dep.get("caller");
                Object callee = dep.get("callee");
                if (caller == null || callee == null) continue;
                String from = resolveNodeId(String.valueOf(caller), aliasToNodeId);
                String to = resolveNodeId(String.valueOf(callee), aliasToNodeId);
                if (from != null && to != null) {
                    addEdge(edges, dedupeEdges, from, to, type);
                }
            }
        } catch (Exception e) {
            warnings.add("Service registry dependencies are unavailable: " + e.getMessage());
            log.warn("Failed to build topology edges: {}", e.getMessage());
        }

        result.put("nodes", nodes);
        result.put("edges", edges);
        result.put("warnings", warnings);
        result.put("generatedAt", java.time.Instant.now().toString());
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
            Map<?, ?> svcHealth = health.get(name) instanceof Map<?, ?> m ? m : null;
            Object statusRaw = svcHealth != null ? svcHealth.get("status") : null;
            String rawStatus = statusRaw != null ? String.valueOf(statusRaw) : "UNKNOWN";
            Map<String, Object> adapter = new LinkedHashMap<>();
            adapter.put("id", "AD-" + String.format("%03d", idx++));
            adapter.put("name", name.replace("-service", ""));
            adapter.put("type", inferAdapterType(name));
            adapter.put("status", mapAdapterStatus(rawStatus));
            adapter.put("rawStatus", rawStatus);
            if (svcHealth != null) {
                adapter.put("probeLatencyMs", svcHealth.get("responseTimeMs"));
                adapter.put("lastPingAt", svcHealth.get("checkedAt"));
                adapter.put("healthSource", svcHealth.get("source"));
                adapter.put("healthReason", svcHealth.get("reason"));
                adapter.put("healthDetail", svcHealth.get("detail"));
            }
            adapters.add(adapter);
        }

        return Result.ok(adapters, TraceContext.getOrCreate());
    }

    // ========== Reconciliation (Payment Runtime authority, tenant scoped) ==========

    @GetMapping("/reconciliation")
    public Result<Map<String, Object>> reconciliation(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search) {
        Map<String, Object> data = reconciliationRuntimeClient.listRecords(page, size, status, search);
        if (data == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Payment Runtime reconciliation API is unavailable");
        }
        return Result.ok(data, TraceContext.getOrCreate());
    }

    @GetMapping("/reconciliation/summary")
    public Result<Map<String, Object>> reconciliationSummary() {
        Map<String, Object> data = reconciliationRuntimeClient.summary();
        if (data == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Payment Runtime reconciliation API is unavailable");
        }
        return Result.ok(data, TraceContext.getOrCreate());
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

    private Double calcPaymentSuccessRate() {
        double success = counterValue("commerce.payments.success");
        double failed = counterValue("commerce.payments.failed");
        double total = success + failed;
        return total > 0 ? (double) Math.round((success / total) * 1000) / 10.0 : null;
    }

    private long countActiveSagas() {
        try {
            return sagaInstanceAdminClient.listSagaInstances(0, 1000, "RUNNING").size();
        } catch (Exception e) {
            log.debug("Saga metrics unavailable: {}", e.getMessage());
            return 0;
        }
    }

    private static String nodeType(String svc, String category, Set<String> runtimeServices) {
        if (runtimeServices.contains(svc)) return "runtime";
        if ("adapter".equalsIgnoreCase(category) || svc.contains("adapter")) return "adapter";
        if (svc.contains("-db") || svc.contains("mysql") || svc.contains("mq") || svc.contains("redis")) return "db";
        if ("consumer".equalsIgnoreCase(category)) return "other";
        return "service";
    }

    private static String mapHealthStatus(String rawStatus) {
        return switch (rawStatus == null ? "" : rawStatus.toUpperCase(Locale.ROOT)) {
            case "UP" -> "healthy";
            case "DOWN" -> "down";
            case "DISABLED" -> "degraded";
            default -> "unknown";
        };
    }

    private static String mapAdapterStatus(String rawStatus) {
        return switch (rawStatus == null ? "" : rawStatus.toUpperCase(Locale.ROOT)) {
            case "UP" -> "connected";
            case "DOWN" -> "disconnected";
            case "DISABLED" -> "degraded";
            default -> "unknown";
        };
    }

    private static String normalizeServiceName(String name) {
        String normalized = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        if (normalized.endsWith("-service")) normalized = normalized.substring(0, normalized.length() - "-service".length());
        return normalized;
    }

    private static String resolveNodeId(String raw, Map<String, String> aliasToNodeId) {
        if (raw == null || raw.isBlank()) return null;
        String exact = aliasToNodeId.get(raw);
        if (exact != null) return exact;
        return aliasToNodeId.get(normalizeServiceName(raw));
    }

    private static void addEdge(List<Map<String, Object>> edges, Set<String> seen,
                                String from, String to, String label) {
        String key = from + "|" + to + "|" + label;
        if (!seen.add(key)) return;
        Map<String, Object> edge = new LinkedHashMap<>();
        edge.put("from", from);
        edge.put("to", to);
        edge.put("label", label);
        edges.add(edge);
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
