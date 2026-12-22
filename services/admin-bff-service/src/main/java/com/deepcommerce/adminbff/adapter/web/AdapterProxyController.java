package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.domain.adapter.*;
import com.deepcommerce.adminbff.domain.entity.OrderEntity;
import com.deepcommerce.adminbff.domain.entity.OrderRepository;
import com.deepcommerce.adminbff.infrastructure.client.CareTicketAdminClient;
import com.deepcommerce.adminbff.infrastructure.client.CustomerAdminClient;
import com.deepcommerce.adminbff.infrastructure.client.MasterDataProjectionClient;
import com.deepcommerce.adminbff.infrastructure.client.OrderAdminClient;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping("/admin/api/v1")
@RequiredArgsConstructor
public class AdapterProxyController {

    private final MessageSource messageSource;
    private final AdapterRepository adapterRepository;
    private final FieldMappingRepository fieldMappingRepository;
    private final CallLogRepository callLogRepository;
    private final AdapterInterfaceRepository adapterInterfaceRepository;
    private final AdapterMetricRepository adapterMetricRepository;
    private final AdapterHealthCheckRepository adapterHealthCheckRepository;
    private final AdapterConfigHistoryRepository adapterConfigHistoryRepository;
    private final OmsSyncRecordRepository omsSyncRecordRepository;
    private final OmsSwitchHistoryRepository omsSwitchHistoryRepository;
    private final OrderRepository orderRepository;
    private final AuditService auditService;
    private final FieldMappingTransformer fieldMappingTransformer;
    private final ObjectMapper objectMapper;
    private final CareTicketAdminClient careTicketAdminClient;
    private final CustomerAdminClient customerAdminClient;
    private final OrderAdminClient orderAdminClient;
    private final MasterDataProjectionClient masterDataProjectionClient;

    @org.springframework.beans.factory.annotation.Value("${ce.admin.care-ticket-writes.enabled:false}")
    private boolean careTicketWritesEnabled;

    private void requireCareTicketWritesEnabled(String action) {
        if (!careTicketWritesEnabled) {
            throw new ResponseStatusException(HttpStatus.GONE,
                "Care tickets are owned by the external CRM/care system; legacy admin-bff care write is retired (" + action + ")");
        }
    }

    private String msg(String code, Object... args) {
        return messageSource.getMessage(code, args, LocaleContextHolder.getLocale());
    }

    // ========== Adapter Registry (Governance) ==========

    private <T> PageResult<T> paginate(List<T> list, int page, int size) {
        int from = page * size;
        int to = Math.min(from + size, list.size());
        List<T> data = from < list.size() ? list.subList(from, to) : List.of();
        return new PageResult<>(data, list.size(), page, size, (long) to < list.size());
    }

    /**
     * Legacy compatibility read only. Integration Runtime /api/v1/integrations/landscape is the
     * authoritative connector directory; new UI surfaces must not read from this legacy store.
     */
    @Deprecated
    @RequirePermission("ic:adapter:view")
    @GetMapping("/adapters")
    public Result<PageResult<Map<String, Object>>> listAdapters(
            @RequestParam(required = false) String type,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Adapter> adapters;
        if (type != null && !type.isEmpty()) {
            adapters = adapterRepository.findByType(type);
        } else {
            adapters = adapterRepository.findAll();
        }
        List<Map<String, Object>> list = adapters.stream()
                .map(this::toAdapterMap)
                .collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @PostMapping("/adapters")
    public Result<Map<String, Object>> createAdapter(@RequestBody Map<String, Object> body) {
        if (legacyEndpointRetired()) throw legacyRetired("POST /adapters");
        String vendor = (String) body.get("vendor");
        if (vendor == null || vendor.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.vendor.required"));
        }
        if (adapterRepository.findByVendor(vendor).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.adapter.alreadyExists", vendor));
        }
        Adapter adapter = new Adapter();
        adapter.setVendor(vendor);
        adapter.setDisplayName((String) body.getOrDefault("displayName", vendor));
        adapter.setType((String) body.get("type"));
        adapter.setVersion((String) body.getOrDefault("version", "1.0"));
        adapter.setProtocol((String) body.getOrDefault("protocol", "HTTP"));
        adapter.setCapabilities((String) body.getOrDefault("capabilities", ""));
        adapter.setDescription((String) body.getOrDefault("description", ""));
        adapter.setActive((Boolean) body.getOrDefault("active", true));
        adapter.setHealthStatus("UP");
        adapter.setWeight(0);
        adapter.setEndpointUrl((String) body.getOrDefault("endpointUrl", ""));
        adapter.setTimeoutMs(5000);
        adapter.setRetryPolicy((String) body.getOrDefault("retryPolicy", "3"));
        adapter.setAuthType((String) body.getOrDefault("authType", "NONE"));
        adapter.setRateLimitQps(100);
        adapter.setSlaMs(1000);
        adapter.setCircuitBreakerEnabled(false);
        Adapter saved = adapterRepository.save(adapter);
        return Result.ok(toAdapterMap(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @DeleteMapping("/adapters/{vendor}")
    public Result<Void> deleteAdapter(@PathVariable String vendor) {
        if (legacyEndpointRetired()) throw legacyRetired("DELETE /adapters/{vendor}");
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.adapter.notFound", vendor)));
        adapterRepository.delete(adapter);
        return Result.ok(TraceContext.getOrCreate());
    }

    /** Legacy compatibility read only; use Integration Runtime landscape/detail APIs instead. */
    @Deprecated
    @RequirePermission("ic:adapter:view")
    @GetMapping("/adapters/{vendor}")
    public Result<Map<String, Object>> getAdapter(@PathVariable String vendor) {
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.adapter.notFound", vendor)));
        Map<String, Object> map = toAdapterMap(adapter);

        // Enrich with governance data
        List<Map<String, Object>> interfaces = adapterInterfaceRepository.findByAdapterVendor(vendor).stream()
                .map(this::toInterfaceMap).collect(Collectors.toList());
        List<Map<String, Object>> fieldMappings = fieldMappingRepository.findByVendor(vendor).stream()
                .map(this::toFieldMap).collect(Collectors.toList());
        List<Map<String, Object>> metrics = adapterMetricRepository.findTop24ByAdapterVendorOrderByWindowStartDesc(vendor).stream()
                .map(this::toMetricMap).collect(Collectors.toList());
        List<Map<String, Object>> healthHistory = adapterHealthCheckRepository.findTop30ByAdapterVendorOrderByCheckedAtDesc(vendor).stream()
                .map(this::toHealthMap).collect(Collectors.toList());
        List<Map<String, Object>> configHistory = adapterConfigHistoryRepository.findByAdapterVendorOrderByChangedAtDesc(vendor).stream()
                .map(this::toConfigHistoryMap).collect(Collectors.toList());

        Map<String, Object> enriched = new java.util.HashMap<>(map);
        enriched.put("interfaces", interfaces);
        enriched.put("fieldMappings", fieldMappings);
        enriched.put("metrics", metrics);
        enriched.put("healthHistory", healthHistory);
        enriched.put("configHistory", configHistory);
        return Result.ok(enriched, TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @PutMapping("/adapters/{vendor}")
    public Result<Map<String, Object>> updateAdapter(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        if (legacyEndpointRetired()) throw legacyRetired("PUT /adapters/{vendor}");
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.adapter.notFound", vendor)));
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";

        List<String> auditableFields = List.of("weight", "active", "healthStatus", "endpointUrl", "timeoutMs",
                "retryPolicy", "rateLimitQps", "slaMs", "circuitBreakerEnabled");

        for (String field : auditableFields) {
            if (body.containsKey(field)) {
                String oldValue = getFieldValue(adapter, field);
                setFieldValue(adapter, field, body.get(field));
                recordConfigChange(vendor, field, oldValue, String.valueOf(body.get(field)), userId);
            }
        }

        adapter.setUpdatedAt(LocalDateTime.now());
        Adapter saved = adapterRepository.save(adapter);
        return Result.ok(toAdapterMap(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @PostMapping("/adapters/{vendor}/heartbeat")
    public Result<Map<String, Object>> heartbeatAdapter(@PathVariable String vendor) {
        if (legacyEndpointRetired()) throw legacyRetired("POST /adapters/{vendor}/heartbeat");
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.adapter.notFound", vendor)));

        // Real probe
        String endpoint = adapter.getEndpointUrl();
        boolean reachable = false;
        int responseTimeMs = 0;
        String detail = "Manual heartbeat triggered";
        if (endpoint != null && !endpoint.isEmpty()) {
            long start = System.currentTimeMillis();
            try {
                URL url = new URL(endpoint);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("HEAD");
                conn.setConnectTimeout(3000);
                conn.setReadTimeout(3000);
                int code = conn.getResponseCode();
                reachable = (code >= 200 && code < 500);
                responseTimeMs = (int) (System.currentTimeMillis() - start);
                detail = "HTTP " + code + " in " + responseTimeMs + "ms";
            } catch (Exception e) {
                responseTimeMs = (int) (System.currentTimeMillis() - start);
                detail = "Probe failed: " + e.getMessage();
                log.warn("Adapter {} heartbeat probe failed: {}", vendor, e.getMessage());
            }
        }

        adapter.setLastHeartbeat(LocalDateTime.now());
        adapter.setHealthStatus(reachable ? "UP" : "DEGRADED");
        Adapter saved = adapterRepository.save(adapter);

        AdapterHealthCheck check = new AdapterHealthCheck();
        check.setAdapterVendor(vendor);
        check.setProbeType("HTTP");
        check.setProbeUrl(endpoint);
        check.setResult(reachable ? "PASS" : "FAIL");
        check.setResultDetail(detail);
        check.setResponseTimeMs(responseTimeMs);
        adapterHealthCheckRepository.save(check);

        if (!reachable) {
            String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";
            auditService.recordAction("ADAPTER", vendor, "HEALTH_DEGRADED", userId, "WARNING", null, detail);
        }

        return Result.ok(toAdapterMap(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/adapters/{vendor}/interfaces")
    public Result<PageResult<Map<String, Object>>> listAdapterInterfaces(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = adapterInterfaceRepository.findByAdapterVendor(vendor).stream()
                .map(this::toInterfaceMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/adapters/{vendor}/metrics")
    public Result<PageResult<Map<String, Object>>> listAdapterMetrics(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = adapterMetricRepository.findTop24ByAdapterVendorOrderByWindowStartDesc(vendor).stream()
                .map(this::toMetricMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/adapters/{vendor}/health-history")
    public Result<PageResult<Map<String, Object>>> listAdapterHealthHistory(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = adapterHealthCheckRepository.findTop30ByAdapterVendorOrderByCheckedAtDesc(vendor).stream()
                .map(this::toHealthMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/adapters/{vendor}/config-history")
    public Result<PageResult<Map<String, Object>>> listAdapterConfigHistory(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = adapterConfigHistoryRepository.findByAdapterVendorOrderByChangedAtDesc(vendor).stream()
                .map(this::toConfigHistoryMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/adapters/aggregate/metrics")
    public Result<Map<String, Object>> aggregateMetrics() {
        List<Adapter> all = adapterRepository.findAll();
        int total = all.size();
        int up = (int) all.stream().filter(a -> "UP".equals(a.getHealthStatus())).count();
        int down = (int) all.stream().filter(a -> "DOWN".equals(a.getHealthStatus()) || "DISABLED".equals(a.getHealthStatus())).count();
        int degraded = (int) all.stream().filter(a -> "DEGRADED".equals(a.getHealthStatus())).count();

        // Aggregate call stats from recent call logs
        List<CallLog> recentLogs = callLogRepository.findTop50ByOrderByCreatedAtDesc();
        int totalCalls = recentLogs.size();
        int successCalls = (int) recentLogs.stream().filter(l -> "SUCCESS".equals(l.getStatus())).count();
        int failCalls = totalCalls - successCalls;
        double avgLatency = recentLogs.stream().filter(l -> l.getDurationMs() != null)
                .mapToInt(CallLog::getDurationMs).average().orElse(0);

        Map<String, Object> result = new java.util.HashMap<>();
        result.put("totalAdapters", total);
        result.put("up", up);
        result.put("down", down);
        result.put("degraded", degraded);
        result.put("totalCalls", totalCalls);
        result.put("successCalls", successCalls);
        result.put("failCalls", failCalls);
        result.put("avgLatencyMs", BigDecimal.valueOf(avgLatency).setScale(1, RoundingMode.HALF_UP));
        result.put("successRate", totalCalls > 0
                ? BigDecimal.valueOf((double) successCalls / totalCalls * 100).setScale(1, RoundingMode.HALF_UP)
                : BigDecimal.ZERO);
        return Result.ok(result, TraceContext.getOrCreate());
    }

    // ========== Private helpers ==========

    private Map<String, Object> toAdapterMap(Adapter a) {
        Map<String, Object> map = new java.util.HashMap<>();
        map.put("id", a.getId());
        map.put("vendor", a.getVendor());
        map.put("displayName", a.getDisplayName());
        map.put("type", a.getType());
        map.put("version", a.getVersion());
        map.put("capabilities", a.getCapabilities() != null ? List.of(a.getCapabilities().split(",")) : List.of());
        map.put("protocol", a.getProtocol());
        map.put("baseUrl", a.getBaseUrl());
        map.put("weight", a.getWeight() != null ? a.getWeight() : 0);
        map.put("healthStatus", a.getHealthStatus() != null ? a.getHealthStatus() : "UNKNOWN");
        map.put("description", a.getDescription());
        map.put("active", a.getActive() != null ? a.getActive() : false);
        map.put("lastHeartbeat", a.getLastHeartbeat() != null ? a.getLastHeartbeat().toString() : null);
        map.put("createdAt", a.getCreatedAt() != null ? a.getCreatedAt().toString() : null);
        // Governance fields
        map.put("endpointUrl", a.getEndpointUrl());
        map.put("timeoutMs", a.getTimeoutMs());
        map.put("retryPolicy", a.getRetryPolicy());
        map.put("authType", a.getAuthType());
        map.put("authConfigHint", a.getAuthConfigHint());
        map.put("circuitBreakerEnabled", a.getCircuitBreakerEnabled());
        map.put("circuitBreakerConfig", a.getCircuitBreakerConfig());
        map.put("rateLimitQps", a.getRateLimitQps());
        map.put("slaMs", a.getSlaMs());
        map.put("ownerTeam", a.getOwnerTeam());
        map.put("docUrl", a.getDocUrl());
        return map;
    }

    private Map<String, Object> toInterfaceMap(AdapterInterface i) {
        Map<String, Object> map = new java.util.HashMap<>();
        map.put("id", i.getId());
        map.put("adapterVendor", i.getAdapterVendor());
        map.put("interfaceCode", i.getInterfaceCode());
        map.put("interfaceName", i.getInterfaceName());
        map.put("httpMethod", i.getHttpMethod());
        map.put("path", i.getPath());
        map.put("description", i.getDescription());
        map.put("status", i.getStatus());
        map.put("createdAt", i.getCreatedAt() != null ? i.getCreatedAt().toString() : null);
        return map;
    }

    private Map<String, Object> toMetricMap(AdapterMetric m) {
        Map<String, Object> map = new java.util.HashMap<>();
        map.put("id", m.getId());
        map.put("adapterVendor", m.getAdapterVendor());
        map.put("windowStart", m.getWindowStart() != null ? m.getWindowStart().toString() : null);
        map.put("windowEnd", m.getWindowEnd() != null ? m.getWindowEnd().toString() : null);
        map.put("totalCalls", m.getTotalCalls());
        map.put("successCalls", m.getSuccessCalls());
        map.put("failureCalls", m.getFailureCalls());
        map.put("successRate", m.getSuccessRate());
        map.put("avgLatencyMs", m.getAvgLatencyMs());
        map.put("p99LatencyMs", m.getP99LatencyMs());
        map.put("qps", m.getQps());
        return map;
    }

    private Map<String, Object> toHealthMap(AdapterHealthCheck h) {
        Map<String, Object> map = new java.util.HashMap<>();
        map.put("id", h.getId());
        map.put("adapterVendor", h.getAdapterVendor());
        map.put("probeType", h.getProbeType());
        map.put("probeUrl", h.getProbeUrl());
        map.put("result", h.getResult());
        map.put("resultDetail", h.getResultDetail());
        map.put("responseTimeMs", h.getResponseTimeMs());
        map.put("checkedAt", h.getCheckedAt() != null ? h.getCheckedAt().toString() : null);
        return map;
    }

    private Map<String, Object> toConfigHistoryMap(AdapterConfigHistory h) {
        Map<String, Object> map = new java.util.HashMap<>();
        map.put("id", h.getId());
        map.put("adapterVendor", h.getAdapterVendor());
        map.put("changeType", h.getChangeType());
        map.put("fieldName", h.getFieldName());
        map.put("oldValue", h.getOldValue());
        map.put("newValue", h.getNewValue());
        map.put("changedBy", h.getChangedBy());
        map.put("changedAt", h.getChangedAt() != null ? h.getChangedAt().toString() : null);
        return map;
    }

    private String getFieldValue(Adapter a, String field) {
        return switch (field) {
            case "weight" -> a.getWeight() != null ? a.getWeight().toString() : "";
            case "active" -> a.getActive() != null ? a.getActive().toString() : "";
            case "healthStatus" -> a.getHealthStatus();
            case "endpointUrl" -> a.getEndpointUrl();
            case "timeoutMs" -> a.getTimeoutMs() != null ? a.getTimeoutMs().toString() : "";
            case "retryPolicy" -> a.getRetryPolicy();
            case "rateLimitQps" -> a.getRateLimitQps() != null ? a.getRateLimitQps().toString() : "";
            case "slaMs" -> a.getSlaMs() != null ? a.getSlaMs().toString() : "";
            case "circuitBreakerEnabled" -> a.getCircuitBreakerEnabled() != null ? a.getCircuitBreakerEnabled().toString() : "";
            default -> "";
        };
    }

    @SuppressWarnings("unchecked")
    private void setFieldValue(Adapter a, String field, Object value) {
        switch (field) {
            case "weight" -> a.setWeight(value instanceof Number n ? n.intValue() : Integer.parseInt(value.toString()));
            case "active" -> a.setActive(value instanceof Boolean b ? b : Boolean.parseBoolean(value.toString()));
            case "healthStatus" -> a.setHealthStatus(value.toString());
            case "endpointUrl" -> a.setEndpointUrl(value.toString());
            case "timeoutMs" -> a.setTimeoutMs(value instanceof Number n ? n.intValue() : Integer.parseInt(value.toString()));
            case "retryPolicy" -> a.setRetryPolicy(value.toString());
            case "rateLimitQps" -> a.setRateLimitQps(value instanceof Number n ? n.intValue() : Integer.parseInt(value.toString()));
            case "slaMs" -> a.setSlaMs(value instanceof Number n ? n.intValue() : Integer.parseInt(value.toString()));
            case "circuitBreakerEnabled" -> a.setCircuitBreakerEnabled(value instanceof Boolean b ? b : Boolean.parseBoolean(value.toString()));
        }
    }

    private void recordConfigChange(String vendor, String field, String oldValue, String newValue, String userId) {
        if (Objects.equals(oldValue, newValue)) return;
        AdapterConfigHistory h = new AdapterConfigHistory();
        h.setAdapterVendor(vendor);
        h.setChangeType("UPDATE");
        h.setFieldName(field);
        h.setOldValue(oldValue);
        h.setNewValue(newValue);
        h.setChangedBy(userId);
        adapterConfigHistoryRepository.save(h);
    }

    // ========== Field Mappings ==========

    @RequirePermission("ic:adapter:view")
    @GetMapping("/field-mappings")
    public Result<PageResult<Map<String, Object>>> listFieldMappings(
            @RequestParam(required = false) String adapterType,
            @RequestParam(required = false) String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<FieldMapping> list;
        if (adapterType != null && !adapterType.isEmpty() && vendor != null && !vendor.isEmpty()) {
            list = fieldMappingRepository.findByAdapterTypeAndVendor(adapterType, vendor);
        } else if (adapterType != null && !adapterType.isEmpty()) {
            list = fieldMappingRepository.findByAdapterType(adapterType);
        } else {
            list = fieldMappingRepository.findAll();
        }
        return Result.ok(paginate(list.stream().map(this::toFieldMap).collect(Collectors.toList()), page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @PostMapping("/field-mappings")
    public Result<Map<String, Object>> saveFieldMapping(@RequestBody Map<String, Object> body) {
        if (legacyEndpointRetired()) throw legacyRetired("POST /field-mappings");
        Long id = body.get("id") != null ? ((Number) body.get("id")).longValue() : null;
        FieldMapping fm = id != null
                ? fieldMappingRepository.findById(id).orElse(new FieldMapping())
                : new FieldMapping();
        fm.setAdapterType((String) body.get("adapterType"));
        fm.setVendor((String) body.get("vendor"));
        fm.setSourceField((String) body.get("sourceField"));
        fm.setTargetField((String) body.get("targetField"));
        fm.setTransformRule((String) body.get("transformRule"));
        fm.setStatus((String) body.getOrDefault("status", "ACTIVE"));
        fm.setActive((Boolean) body.getOrDefault("active", true));
        fm.setSortOrder(body.get("sortOrder") != null ? ((Number) body.get("sortOrder")).intValue() : 0);
        FieldMapping saved = fieldMappingRepository.save(fm);
        return Result.ok(toFieldMap(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @DeleteMapping("/field-mappings/{id}")
    public Result<Void> deleteFieldMapping(@PathVariable Long id) {
        if (legacyEndpointRetired()) throw legacyRetired("DELETE /field-mappings/{id}");
        fieldMappingRepository.deleteById(id);
        return Result.ok(TraceContext.getOrCreate());
    }

    private Map<String, Object> toFieldMap(FieldMapping f) {
        Map<String, Object> map = new java.util.HashMap<>();
        map.put("id", f.getId());
        map.put("adapterType", f.getAdapterType());
        map.put("vendor", f.getVendor());
        String adapterDisplayName = f.getVendor() != null
                ? adapterRepository.findByVendor(f.getVendor()).map(Adapter::getDisplayName).orElse(f.getVendor())
                : f.getVendor();
        map.put("adapterDisplayName", adapterDisplayName);
        map.put("sourceField", f.getSourceField());
        map.put("targetField", f.getTargetField());
        map.put("transformRule", f.getTransformRule() != null ? f.getTransformRule() : "");
        map.put("status", f.getStatus() != null ? f.getStatus() : "ACTIVE");
        map.put("active", f.getActive() != null ? f.getActive() : true);
        map.put("sortOrder", f.getSortOrder() != null ? f.getSortOrder() : 0);
        map.put("createdAt", f.getCreatedAt() != null ? f.getCreatedAt().toString() : null);
        return map;
    }

    // ========== Call Logs ==========

    @RequirePermission("ic:adapter:view")
    @GetMapping("/call-logs")
    public Result<PageResult<Map<String, Object>>> listCallLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = callLogRepository.findTop50ByOrderByCreatedAtDesc().stream()
                .map(this::toCallLogMap)
                .collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/call-logs/{vendor}")
    public Result<PageResult<Map<String, Object>>> listCallLogsByVendor(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = callLogRepository.findByAdapterVendorOrderByCreatedAtDesc(vendor).stream()
                .map(this::toCallLogMap)
                .collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    private Map<String, Object> toCallLogMap(CallLog c) {
        Map<String, Object> map = new java.util.HashMap<>();
        map.put("id", c.getId());
        map.put("adapterVendor", c.getAdapterVendor());
        map.put("adapterType", c.getAdapterType());
        map.put("method", c.getMethod());
        map.put("requestId", c.getRequestId());
        map.put("status", c.getStatus());
        map.put("durationMs", c.getDurationMs() != null ? c.getDurationMs() : 0);
        map.put("requestBody", c.getRequestBody() != null ? c.getRequestBody() : "");
        map.put("responseBody", c.getResponseBody() != null ? c.getResponseBody() : "");
        map.put("errorMessage", c.getErrorMessage() != null ? c.getErrorMessage() : "");
        map.put("createdAt", c.getCreatedAt() != null ? c.getCreatedAt().toString() : null);
        return map;
    }

    // ========== Legacy placeholders ==========

    @RequirePermission("oc:order:view")
    @GetMapping("/after-sales")
    public Result<Map<String, Object>> listAfterSales(@RequestParam(defaultValue = "0") int page,
                                                       @RequestParam(defaultValue = "10") int size,
                                                       @RequestParam(required = false) String status,
                                                       @RequestParam(required = false) String search) {
        List<Map<String, Object>> projected = masterDataProjectionClient.itemsWithMetadata("care-tickets");
        if (projected == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "After-sales CRM master projection is unavailable; check Integration Runtime CRM sync");
        }
        List<Map<String, Object>> all = projected.stream().map(this::mapProjectedTicket).collect(Collectors.toList());
        if (status != null && !status.isBlank()) {
            all = all.stream().filter(t -> status.equalsIgnoreCase(String.valueOf(t.get("status")))).collect(Collectors.toList());
        }
        if (search != null && !search.isBlank()) {
            String needle = search.toLowerCase();
            all = all.stream().filter(t -> containsIgnoreCase(t.get("ticketNo"), needle)
                || containsIgnoreCase(t.get("orderNo"), needle)
                || containsIgnoreCase(t.get("subject"), needle)).collect(Collectors.toList());
        }
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        int from = safePage * safeSize;
        int to = Math.min(from + safeSize, all.size());
        List<Map<String, Object>> data = from < all.size() ? all.subList(from, to) : List.of();
        Map<String, Object> result = new HashMap<>();
        result.put("data", data);
        result.put("total", all.size());
        result.put("page", safePage);
        result.put("size", safeSize);
        result.put("hasNext", (long) to < all.size());
        result.put("source", "INTEGRATION_PROJECTION");
        return Result.ok(result, TraceContext.getOrCreate());
    }

    private Map<String, Object> mapProjectedTicket(Map<String, Object> m) {
        Map<String, Object> map = new HashMap<>();
        Long id = m.get("id") instanceof Number n ? n.longValue() : null;
        if (id == null && m.get("_sourceId") != null) {
            try { id = Long.parseLong(String.valueOf(m.get("_sourceId"))); } catch (Exception ignored) { id = null; }
        }
        map.put("id", id);
        map.put("ticketNo", m.get("ticketNo"));
        map.put("orderNo", m.get("orderNo"));
        map.put("customerId", m.get("customerId"));
        map.put("type", m.get("type"));
        map.put("status", m.get("status"));
        map.put("priority", m.get("priority"));
        map.put("subject", m.get("subject"));
        map.put("description", m.get("description"));
        map.put("assignedTo", m.get("assignedTo"));
        map.put("returnReason", m.get("returnReason"));
        map.put("refundStatus", m.get("refundStatus"));
        map.put("createdAt", m.get("createdAt"));
        map.put("updatedAt", m.get("updatedAt"));
        Object syncState = m.get("syncState");
        if (syncState == null) {
            Object syncStatus = m.get("_syncStatus");
            syncState = syncStatus == null ? "SYNCED" : String.valueOf(syncStatus);
        }
        map.put("syncState", syncState);
        Object diffs = m.get("syncDiffs");
        map.put("syncDiffs", diffs instanceof List<?> list ? list : List.of());
        map.put("sourceSystem", m.get("_sourceSystem"));
        map.put("syncStatus", m.get("_syncStatus"));
        map.put("syncedAt", m.get("_syncedAt"));
        return map;
    }

    private static boolean containsIgnoreCase(Object value, String needle) {
        return value != null && String.valueOf(value).toLowerCase().contains(needle);
    }

    @RequirePermission("oc:care:handle")
    @PutMapping("/after-sales/{id}")
    public Result<Map<String, Object>> updateAfterSales(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        requireCareTicketWritesEnabled("updateAfterSales");
        com.deepcommerce.proto.care.CareTicket entity = careTicketAdminClient.getCareTicket(id);
        if (entity == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.careTicket.notFound"));
        }
        String status = body.get("status") instanceof String s ? s : entity.getStatus();
        String assignedTo = body.get("assignedTo") instanceof String s ? s : entity.getAssignedTo();
        com.deepcommerce.proto.care.UpdateCareTicketRequest req = com.deepcommerce.proto.care.UpdateCareTicketRequest.newBuilder()
                .setId(id)
                .setTicketNo(entity.getTicketNo())
                .setOrderNo(entity.getOrderNo())
                .setCustomerId(entity.getCustomerId())
                .setType(entity.getType())
                .setStatus(status)
                .setPriority(entity.getPriority())
                .setSubject(entity.getSubject())
                .setDescription(entity.getDescription())
                .setAssignedTo(assignedTo)
                .build();
        com.deepcommerce.proto.care.CareTicket updated = careTicketAdminClient.updateCareTicket(req);
        Map<String, Object> map = new HashMap<>();
        map.put("id", updated.getId());
        map.put("ticketNo", updated.getTicketNo());
        map.put("status", updated.getStatus());
        map.put("assignedTo", updated.getAssignedTo());
        return Result.ok(map, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/after-sales/batch-update-status")
    public Result<List<Map<String, Object>>> batchUpdateAfterSalesStatus(@RequestBody Map<String, Object> request) {
        requireCareTicketWritesEnabled("batchUpdateAfterSalesStatus");
        @SuppressWarnings("unchecked")
        List<Integer> idInts = (List<Integer>) request.get("ids");
        String status = (String) request.get("status");
        List<Long> ids = idInts.stream().map(Integer::longValue).toList();
        var updated = careTicketAdminClient.bulkUpdateCareTicketStatus(ids, status);
        List<Map<String, Object>> results = updated.stream().map(t -> {
            Map<String, Object> map = new HashMap<>();
            map.put("id", t.getId());
            map.put("ticketNo", t.getTicketNo());
            map.put("status", t.getStatus());
            map.put("assignedTo", t.getAssignedTo());
            return map;
        }).collect(Collectors.toList());
        return Result.ok(results, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/after-sales")
    public Result<Map<String, Object>> createAfterSales(@RequestBody Map<String, Object> body) {
        requireCareTicketWritesEnabled("createAfterSales");
        com.deepcommerce.proto.care.CreateCareTicketRequest.Builder builder = com.deepcommerce.proto.care.CreateCareTicketRequest.newBuilder();
        if (body.get("ticketNo") instanceof String s) builder.setTicketNo(s);
        if (body.get("orderNo") instanceof String s) builder.setOrderNo(s);
        if (body.get("customerId") instanceof String s) builder.setCustomerId(s);
        if (body.get("type") instanceof String s) builder.setType(s);
        if (body.get("status") instanceof String s) builder.setStatus(s);
        if (body.get("priority") instanceof String s) builder.setPriority(s);
        if (body.get("subject") instanceof String s) builder.setSubject(s);
        if (body.get("description") instanceof String s) builder.setDescription(s);
        if (body.get("assignedTo") instanceof String s) builder.setAssignedTo(s);
        com.deepcommerce.proto.care.CareTicket created = careTicketAdminClient.createCareTicket(builder.build());
        Map<String, Object> map = new HashMap<>();
        map.put("id", created.getId());
        map.put("ticketNo", created.getTicketNo());
        map.put("status", created.getStatus());
        return Result.ok(map, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/after-sales/{id}/comments")
    public Result<List<Map<String, Object>>> listAfterSalesComments(@PathVariable Long id) {
        var comments = careTicketAdminClient.listCareTicketCommentsStrict(id);
        if (comments == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "After-sales CRM comment source is unavailable; check Integration Runtime CRM sync");
        }
        List<Map<String, Object>> results = comments.stream().map(c -> {
            Map<String, Object> map = new HashMap<>();
            map.put("id", c.getId());
            map.put("ticketId", c.getTicketId());
            map.put("author", c.getAuthor());
            map.put("content", c.getContent());
            map.put("createdAt", c.getCreatedAt());
            return map;
        }).collect(Collectors.toList());
        return Result.ok(results, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/after-sales/{id}/comments")
    public Result<Map<String, Object>> addAfterSalesComment(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        requireCareTicketWritesEnabled("addAfterSalesComment");
        String author = body.get("author") instanceof String s ? s : (UserContext.get() != null ? UserContext.get().getUsername() : "system");
        String content = body.get("content") instanceof String s ? s : "";
        var comment = careTicketAdminClient.addCareTicketComment(id, author, content);
        Map<String, Object> map = new HashMap<>();
        map.put("id", comment.getId());
        map.put("ticketId", comment.getTicketId());
        map.put("author", comment.getAuthor());
        map.put("content", comment.getContent());
        map.put("createdAt", comment.getCreatedAt());
        return Result.ok(map, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/after-sales/{id}/customer-360")
    public Result<Map<String, Object>> getCustomer360(@PathVariable Long id) {
        List<Map<String, Object>> projected = masterDataProjectionClient.itemsWithMetadata("care-tickets");
        if (projected == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "After-sales CRM master projection is unavailable; check Integration Runtime CRM sync");
        }
        Map<String, Object> ticket = projected.stream().map(this::mapProjectedTicket)
            .filter(t -> id.equals(t.get("id")))
            .findFirst().orElse(null);
        if (ticket == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.careTicket.notFound"));
        }
        String customerNo = ticket.get("customerId") == null ? null : String.valueOf(ticket.get("customerId"));
        var customer = customerAdminClient.getCustomerByCustomerNo(customerNo);
        if (customer == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.customer.notFound"));
        }
        var orders = orderAdminClient.listOrdersAdmin(0, 100, "", String.valueOf(customer.getId()), "");
        int orderCount = orders.size();
        double totalSpent = orders.stream().mapToDouble(o -> {
            try { return Double.parseDouble(o.getTotalAmount()); } catch (Exception e) { return 0.0; }
        }).sum();
        String lastOrderAt = orders.stream()
                .filter(o -> o.getCreatedAt() != null && !o.getCreatedAt().isEmpty())
                .max(java.util.Comparator.comparing(com.deepcommerce.proto.order.OrderAdminResponse::getCreatedAt))
                .map(com.deepcommerce.proto.order.OrderAdminResponse::getCreatedAt)
                .orElse(null);
        String lastOrderStatus = orders.stream()
                .filter(o -> o.getStatus() != null && !o.getStatus().isEmpty())
                .max(java.util.Comparator.comparing(com.deepcommerce.proto.order.OrderAdminResponse::getCreatedAt))
                .map(com.deepcommerce.proto.order.OrderAdminResponse::getStatus)
                .orElse(null);
        Map<String, Object> customerMap = new HashMap<>();
        customerMap.put("id", customer.getId());
        customerMap.put("customerNo", customer.getCustomerNo());
        customerMap.put("name", customer.getName());
        customerMap.put("phone", customer.getPhone());
        customerMap.put("email", customer.getEmail());
        customerMap.put("tier", customer.getTier());
        customerMap.put("status", customer.getStatus());
        customerMap.put("createdAt", customer.getCreatedAt());
        Map<String, Object> orderStats = new HashMap<>();
        orderStats.put("count", orderCount);
        orderStats.put("totalSpent", totalSpent);
        orderStats.put("lastOrderAt", lastOrderAt);
        orderStats.put("lastOrderStatus", lastOrderStatus);
        List<Map<String, Object>> recentOrders = orders.stream().limit(5).map(o -> {
            Map<String, Object> m = new HashMap<>();
            m.put("orderNo", o.getOrderNo());
            m.put("status", o.getStatus());
            m.put("totalAmount", o.getTotalAmount());
            m.put("currency", o.getCurrency());
            m.put("createdAt", o.getCreatedAt());
            return m;
        }).collect(Collectors.toList());
        Map<String, Object> result = new HashMap<>();
        result.put("customer", customerMap);
        result.put("orderStats", orderStats);
        result.put("recentOrders", recentOrders);
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/notification-templates")
    public Result<PageResult<Map<String, Object>>> listNotificationTemplates(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        log.warn("Notification-template endpoint not yet implemented - returning empty");
        return Result.ok(paginate(List.of(), page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @PostMapping("/notification-templates")
    public Result<Map<String, Object>> saveNotificationTemplate(@RequestBody Map<String, Object> body) {
        log.warn("Notification-template save endpoint not yet implemented");
        return Result.ok(body, TraceContext.getOrCreate());
    }

    // ========== OMS Sync Records ==========

    @RequirePermission("ic:adapter:view")
    @GetMapping("/adapters/{vendor}/sync-records")
    public Result<PageResult<Map<String, Object>>> listSyncRecords(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = omsSyncRecordRepository.findTop20ByVendorOrderByCreatedAtDesc(vendor).stream()
                .map(this::toSyncRecordMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/adapters/sync-summary/{vendor}")
    public Result<Map<String, Object>> syncSummary(@PathVariable String vendor) {
        long pending = omsSyncRecordRepository.countByVendorAndStatus(vendor, "PENDING");
        long syncing = omsSyncRecordRepository.countByVendorAndStatus(vendor, "SYNCING");
        long failed = omsSyncRecordRepository.countByVendorAndStatus(vendor, "FAILED");
        long success = omsSyncRecordRepository.countByVendorAndStatus(vendor, "SUCCESS");
        long retrying = omsSyncRecordRepository.countByVendorAndStatus(vendor, "RETRYING");
        Map<String, Object> summary = new HashMap<>();
        summary.put("pending", pending);
        summary.put("syncing", syncing);
        summary.put("failed", failed);
        summary.put("success", success);
        summary.put("retrying", retrying);
        summary.put("total", pending + syncing + failed + success + retrying);
        return Result.ok(summary, TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @PostMapping("/adapters/{vendor}/sync-records")
    public Result<Map<String, Object>> createSyncRecord(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        if (legacyEndpointRetired()) throw legacyRetired("POST /adapters/{vendor}/sync-records");
        OmsSyncRecord record = new OmsSyncRecord();
        record.setVendor(vendor);
        record.setOrderNo((String) body.getOrDefault("orderNo", "SIM-" + System.currentTimeMillis()));
        record.setSyncType((String) body.getOrDefault("syncType", "ORDER_PUSH"));
        record.setStatus((String) body.getOrDefault("status", "PENDING"));
        record.setErrorMessage((String) body.get("errorMessage"));
        record.setRetryCount((Integer) body.getOrDefault("retryCount", 0));
        omsSyncRecordRepository.save(record);
        return Result.ok(toSyncRecordMap(record), TraceContext.getOrCreate());
    }

    // ========== OMS Switch History ==========

    @RequirePermission("ic:adapter:view")
    @GetMapping("/adapters/switch-history")
    public Result<PageResult<Map<String, Object>>> listSwitchHistory(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = omsSwitchHistoryRepository.findTop20ByOrderBySwitchedAtDesc().stream()
                .map(this::toSwitchHistoryMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:switch")
    @PostMapping("/adapters/switch-history")
    public Result<Map<String, Object>> recordSwitch(@RequestBody Map<String, Object> body) {
        if (legacyEndpointRetired()) throw legacyRetired("POST /adapters/switch-history");
        OmsSwitchHistory history = new OmsSwitchHistory();
        history.setFromVendor((String) body.get("fromVendor"));
        history.setToVendor((String) body.get("toVendor"));
        history.setReason((String) body.get("reason"));
        history.setOperatedBy((String) body.getOrDefault("operatedBy", "system"));
        omsSwitchHistoryRepository.save(history);
        return Result.ok(toSwitchHistoryMap(history), TraceContext.getOrCreate());
    }

    // ========== Interface Test ==========

    @RequirePermission("ic:adapter:config")
    @PostMapping("/adapters/{vendor}/test-interface")
    public Result<Map<String, Object>> testInterface(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        if (legacyEndpointRetired()) throw legacyRetired("POST /adapters/{vendor}/test-interface");
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.adapter.notFound", vendor)));
        String baseUrl = adapter.getEndpointUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.endpointNotConfigured"));
        }
        String path = (String) body.get("path");
        String method = ((String) body.getOrDefault("httpMethod", "GET")).toUpperCase();
        String fullUrl = baseUrl.endsWith("/") ? baseUrl + (path.startsWith("/") ? path.substring(1) : path) : baseUrl + (path.startsWith("/") ? path : "/" + path);

        // P1: Load active field mappings sorted by sortOrder
        List<FieldMapping> mappings = fieldMappingRepository.findByVendor(vendor).stream()
                .filter(fm -> Boolean.TRUE.equals(fm.getActive()))
                .sorted(Comparator.comparingInt(fm -> fm.getSortOrder() != null ? fm.getSortOrder() : 0))
                .collect(Collectors.toList());

        // P1: Transform request body (CE -> OMS)
        String originalRequestBody = body.get("requestBody") != null ? body.get("requestBody").toString() : "";
        String transformedRequestBody = originalRequestBody;
        if (!mappings.isEmpty() && !originalRequestBody.isBlank()) {
            try {
                Map<String, Object> sourceMap = objectMapper.readValue(originalRequestBody, Map.class);
                Map<String, Object> transformedMap = fieldMappingTransformer.transform(sourceMap, mappings);
                transformedRequestBody = objectMapper.writeValueAsString(transformedMap);
            } catch (Exception e) {
                log.warn("Field mapping transform failed for vendor {} request: {}", vendor, e.getMessage());
            }
        }

        long start = System.currentTimeMillis();
        int statusCode = 0;
        String responseBody = "";
        boolean success = false;
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(fullUrl).openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(adapter.getTimeoutMs() != null ? adapter.getTimeoutMs() : 5000);
            conn.setReadTimeout(adapter.getTimeoutMs() != null ? adapter.getTimeoutMs() : 5000);
            conn.setRequestProperty("Content-Type", "application/json");
            if (body.get("headers") instanceof Map<?, ?> h) {
                h.forEach((k, v) -> conn.setRequestProperty((String) k, (String) v));
            }
            if (method.equals("POST") || method.equals("PUT") || method.equals("PATCH")) {
                conn.setDoOutput(true);
                try (var os = conn.getOutputStream()) { os.write(transformedRequestBody.getBytes()); }
            }
            statusCode = conn.getResponseCode();
            try (var is = statusCode < 400 ? conn.getInputStream() : conn.getErrorStream()) {
                if (is != null) responseBody = new String(is.readAllBytes());
            }
            success = statusCode >= 200 && statusCode < 300;
        } catch (Exception e) {
            log.warn("Interface test failed for {}: {}", vendor, e.getMessage());
            responseBody = e.getMessage();
        }
        long duration = System.currentTimeMillis() - start;

        // P1: Reverse-transform response body (OMS -> CE)
        String displayResponseBody = responseBody;
        if (!mappings.isEmpty() && !responseBody.isBlank() && success) {
            try {
                Map<String, Object> respMap = objectMapper.readValue(responseBody, Map.class);
                Map<String, Object> reversedMap = fieldMappingTransformer.reverseTransform(respMap, mappings);
                displayResponseBody = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(reversedMap);
            } catch (Exception e) {
                log.warn("Field mapping reverse-transform failed for vendor {} response: {}", vendor, e.getMessage());
            }
        }

        // Record call log
        CallLog callLog = new CallLog();
        callLog.setAdapterVendor(vendor);
        callLog.setAdapterType(adapter.getType());
        callLog.setMethod(method + " " + path);
        callLog.setStatus(success ? "SUCCESS" : (statusCode > 0 ? "FAILED" : "FAILED"));
        callLog.setDurationMs((int) duration);
        callLog.setRequestBody(originalRequestBody.length() > 2000 ? originalRequestBody.substring(0, 2000) : originalRequestBody);
        callLog.setResponseBody(displayResponseBody.length() > 2000 ? displayResponseBody.substring(0, 2000) : displayResponseBody);
        callLog.setErrorMessage(success ? null : responseBody);
        callLog.setCreatedAt(LocalDateTime.now());
        callLogRepository.save(callLog);

        Map<String, Object> result = new HashMap<>();
        result.put("success", success);
        result.put("statusCode", statusCode);
        result.put("durationMs", duration);
        result.put("responseBody", displayResponseBody.length() > 2000 ? displayResponseBody.substring(0, 2000) : displayResponseBody);
        result.put("transformedRequest", transformedRequestBody.length() > 2000 ? transformedRequestBody.substring(0, 2000) : transformedRequestBody);
        result.put("mappingApplied", !mappings.isEmpty());
        return Result.ok(result, TraceContext.getOrCreate());
    }

    // ========== OMS Handoff (real order push) ==========

    /**
     * Internal reusable handoff logic. Called by both the handoff endpoint and sync retry.
     */
    private HandoffResult performHandoff(String vendor, String orderNo) {
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.adapter.notFound", vendor)));
        String baseUrl = adapter.getEndpointUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.endpointNotConfigured"));
        }

        OrderEntity order = orderRepository.findByOrderNo(orderNo)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.order.notFoundByNo", orderNo)));
        Map<String, Object> sourceMap = new LinkedHashMap<>();
        sourceMap.put("orderNo", order.getOrderNo());
        sourceMap.put("status", order.getStatus());
        sourceMap.put("totalAmount", order.getTotalAmount());
        sourceMap.put("currency", order.getCurrency());
        sourceMap.put("customerId", order.getCustomerId());
        sourceMap.put("channel", order.getChannel());
        sourceMap.put("createdAt", order.getCreatedAt() != null ? order.getCreatedAt().toString() : null);

        List<FieldMapping> mappings = fieldMappingRepository.findByVendor(vendor).stream()
                .filter(fm -> Boolean.TRUE.equals(fm.getActive()))
                .sorted(Comparator.comparingInt(fm -> fm.getSortOrder() != null ? fm.getSortOrder() : 0))
                .collect(Collectors.toList());

        Map<String, Object> targetMap = fieldMappingTransformer.transform(sourceMap, mappings);
        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(targetMap);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, msg("error.serializeOrderFailed"));
        }

        String path = "/orders/handoff";
        String method = "POST";
        List<AdapterInterface> ifaces = adapterInterfaceRepository.findByAdapterVendor(vendor);
        Optional<AdapterInterface> handoffIface = ifaces.stream()
                .filter(i -> "handoff".equals(i.getInterfaceCode()) || (i.getPath() != null && i.getPath().contains("handoff")))
                .findFirst();
        if (handoffIface.isPresent()) {
            path = handoffIface.get().getPath();
            method = handoffIface.get().getHttpMethod();
        }
        String fullUrl = baseUrl.endsWith("/") ? baseUrl + (path.startsWith("/") ? path.substring(1) : path) : baseUrl + (path.startsWith("/") ? path : "/" + path);

        long start = System.currentTimeMillis();
        int statusCode = 0;
        String responseBody = "";
        boolean success = false;
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(fullUrl).openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(adapter.getTimeoutMs() != null ? adapter.getTimeoutMs() : 5000);
            conn.setReadTimeout(adapter.getTimeoutMs() != null ? adapter.getTimeoutMs() : 5000);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);
            try (var os = conn.getOutputStream()) { os.write(requestBody.getBytes()); }
            statusCode = conn.getResponseCode();
            try (var is = statusCode < 400 ? conn.getInputStream() : conn.getErrorStream()) {
                if (is != null) responseBody = new String(is.readAllBytes());
            }
            success = statusCode >= 200 && statusCode < 300;
        } catch (Exception e) {
            log.warn("Handoff failed for vendor {} order {}: {}", vendor, orderNo, e.getMessage());
            responseBody = e.getMessage();
        }
        long duration = System.currentTimeMillis() - start;

        // Record call log
        CallLog callLog = new CallLog();
        callLog.setAdapterVendor(vendor);
        callLog.setAdapterType(adapter.getType());
        callLog.setMethod(method + " " + path);
        callLog.setStatus(success ? "SUCCESS" : "FAILED");
        callLog.setDurationMs((int) duration);
        callLog.setRequestBody(requestBody.length() > 2000 ? requestBody.substring(0, 2000) : requestBody);
        callLog.setResponseBody(responseBody.length() > 2000 ? responseBody.substring(0, 2000) : responseBody);
        callLog.setErrorMessage(success ? null : responseBody);
        callLog.setCreatedAt(LocalDateTime.now());
        callLogRepository.save(callLog);

        return new HandoffResult(success, statusCode, duration, responseBody, !mappings.isEmpty());
    }

    private record HandoffResult(boolean success, int statusCode, long durationMs, String responseBody, boolean mappingApplied) {}

    @RequirePermission("ic:adapter:config")
    @PostMapping("/adapters/{vendor}/handoff")
    @Transactional
    public Result<Map<String, Object>> handoffOrder(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        Adapter handoffAdapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.adapter.notFound", vendor)));
        assertNotPaymentAdapter(handoffAdapter);
        String orderNo = (String) body.get("orderNo");
        if (orderNo == null || orderNo.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.orderNo.required"));
        }
        HandoffResult result = performHandoff(vendor, orderNo);

        OmsSyncRecord syncRecord = new OmsSyncRecord();
        syncRecord.setVendor(vendor);
        syncRecord.setOrderNo(orderNo);
        syncRecord.setSyncType("ORDER_PUSH");
        syncRecord.setStatus(result.success() ? "SUCCESS" : "FAILED");
        syncRecord.setErrorMessage(result.success() ? null : result.responseBody());
        syncRecord.setRetryCount(0);
        omsSyncRecordRepository.save(syncRecord);

        Map<String, Object> resp = new HashMap<>();
        resp.put("success", result.success());
        resp.put("statusCode", result.statusCode());
        resp.put("durationMs", result.durationMs());
        resp.put("orderNo", orderNo);
        resp.put("vendor", vendor);
        resp.put("responseBody", result.responseBody().length() > 2000 ? result.responseBody().substring(0, 2000) : result.responseBody());
        resp.put("mappingApplied", result.mappingApplied());
        resp.put("syncRecordId", syncRecord.getId());
        return Result.ok(resp, TraceContext.getOrCreate());
    }

    // ========== OMS Cancel (compensation) ==========

    @RequirePermission("ic:adapter:config")
    @PostMapping("/adapters/{vendor}/cancel")
    @Transactional
    public Result<Map<String, Object>> cancelOrder(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        String orderNo = (String) body.get("orderNo");
        if (orderNo == null || orderNo.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.orderNo.required"));
        }
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.adapter.notFound", vendor)));
        assertNotPaymentAdapter(adapter);
        String baseUrl = adapter.getEndpointUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.endpointNotConfigured"));
        }

        // Determine cancel endpoint from interface contract
        String path = "/orders/cancel";
        String method = "POST";
        List<AdapterInterface> ifaces = adapterInterfaceRepository.findByAdapterVendor(vendor);
        Optional<AdapterInterface> cancelIface = ifaces.stream()
                .filter(i -> "cancel".equals(i.getInterfaceCode()) || (i.getPath() != null && i.getPath().contains("cancel")))
                .findFirst();
        if (cancelIface.isPresent()) {
            path = cancelIface.get().getPath();
            method = cancelIface.get().getHttpMethod();
        }
        String fullUrl = baseUrl.endsWith("/") ? baseUrl + (path.startsWith("/") ? path.substring(1) : path) : baseUrl + (path.startsWith("/") ? path : "/" + path);

        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(Map.of("orderNo", orderNo));
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, msg("error.serializeCancelFailed"));
        }

        long start = System.currentTimeMillis();
        int statusCode = 0;
        String responseBody = "";
        boolean success = false;
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(fullUrl).openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(adapter.getTimeoutMs() != null ? adapter.getTimeoutMs() : 5000);
            conn.setReadTimeout(adapter.getTimeoutMs() != null ? adapter.getTimeoutMs() : 5000);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);
            try (var os = conn.getOutputStream()) { os.write(requestBody.getBytes()); }
            statusCode = conn.getResponseCode();
            try (var is = statusCode < 400 ? conn.getInputStream() : conn.getErrorStream()) {
                if (is != null) responseBody = new String(is.readAllBytes());
            }
            success = statusCode >= 200 && statusCode < 300;
        } catch (Exception e) {
            log.warn("Cancel failed for vendor {} order {}: {}", vendor, orderNo, e.getMessage());
            responseBody = e.getMessage();
        }
        long duration = System.currentTimeMillis() - start;

        // Record call log
        CallLog callLog = new CallLog();
        callLog.setAdapterVendor(vendor);
        callLog.setAdapterType(adapter.getType());
        callLog.setMethod(method + " " + path);
        callLog.setStatus(success ? "SUCCESS" : "FAILED");
        callLog.setDurationMs((int) duration);
        callLog.setRequestBody(requestBody);
        callLog.setResponseBody(responseBody.length() > 2000 ? responseBody.substring(0, 2000) : responseBody);
        callLog.setErrorMessage(success ? null : responseBody);
        callLog.setCreatedAt(LocalDateTime.now());
        callLogRepository.save(callLog);

        // Update sync record status if exists
        List<OmsSyncRecord> records = omsSyncRecordRepository.findByVendor(vendor).stream()
                .filter(r -> orderNo.equals(r.getOrderNo()))
                .toList();
        for (OmsSyncRecord r : records) {
            r.setStatus("CANCELLED");
            r.setUpdatedAt(LocalDateTime.now());
            omsSyncRecordRepository.save(r);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("success", success);
        result.put("statusCode", statusCode);
        result.put("durationMs", duration);
        result.put("orderNo", orderNo);
        result.put("vendor", vendor);
        return Result.ok(result, TraceContext.getOrCreate());
    }

    // ========== Sync Retry ==========

    @RequirePermission("ic:adapter:config")
    @PostMapping("/adapters/{vendor}/sync-retry/{id}")
    @Transactional
    public Result<Map<String, Object>> retrySyncRecord(@PathVariable String vendor, @PathVariable Long id) {
        if (legacyEndpointRetired()) throw legacyRetired("POST /adapters/{vendor}/sync-retry/{id}");
        OmsSyncRecord record = omsSyncRecordRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.crm.syncRecordNotFound")));
        if (!record.getVendor().equals(vendor)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.vendorMismatch"));
        }
        record.setRetryCount(record.getRetryCount() != null ? record.getRetryCount() + 1 : 1);
        record.setUpdatedAt(LocalDateTime.now());

        // Real re-push for ORDER_PUSH sync records
        if ("ORDER_PUSH".equals(record.getSyncType()) && record.getOrderNo() != null) {
            try {
                HandoffResult handoff = performHandoff(vendor, record.getOrderNo());
                record.setStatus(handoff.success() ? "SUCCESS" : "FAILED");
                record.setErrorMessage(handoff.success() ? null : handoff.responseBody());
            } catch (Exception e) {
                log.warn("Sync retry handoff failed for vendor {} record {}: {}", vendor, id, e.getMessage());
                record.setStatus("FAILED");
                record.setErrorMessage(e.getMessage());
            }
        } else {
            // For other sync types, reset to PENDING (awaiting background processing)
            record.setStatus("PENDING");
            record.setErrorMessage(null);
        }

        omsSyncRecordRepository.save(record);
        return Result.ok(toSyncRecordMap(record), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @PostMapping("/adapters/{vendor}/sync-trigger")
    public Result<Map<String, Object>> triggerSync(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        if (legacyEndpointRetired()) throw legacyRetired("POST /adapters/{vendor}/sync-trigger");
        String orderNo = (String) body.get("orderNo");
        String syncType = (String) body.getOrDefault("syncType", "MANUAL_TRIGGER");
        OmsSyncRecord record = new OmsSyncRecord();
        record.setVendor(vendor);
        record.setOrderNo(orderNo != null ? orderNo : "MANUAL-" + System.currentTimeMillis());
        record.setSyncType(syncType);
        record.setStatus("PENDING");
        record.setRetryCount(0);
        omsSyncRecordRepository.save(record);
        return Result.ok(toSyncRecordMap(record), TraceContext.getOrCreate());
    }

    // ========== Interface Contract CRUD ==========

    @RequirePermission("ic:adapter:config")
    @PostMapping("/adapters/{vendor}/interfaces")
    public Result<Map<String, Object>> createInterface(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        if (legacyEndpointRetired()) throw legacyRetired("POST /adapters/{vendor}/interfaces");
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.adapter.notFound", vendor)));
        AdapterInterface iface = new AdapterInterface();
        iface.setAdapterVendor(vendor);
        iface.setHttpMethod((String) body.getOrDefault("httpMethod", "GET"));
        iface.setPath((String) body.get("path"));
        iface.setInterfaceName((String) body.get("interfaceName"));
        iface.setStatus((String) body.getOrDefault("status", "ACTIVE"));
        AdapterInterface saved = adapterInterfaceRepository.save(iface);
        return Result.ok(toInterfaceMap(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @PutMapping("/adapters/{vendor}/interfaces/{id}")
    public Result<Map<String, Object>> updateInterface(@PathVariable String vendor, @PathVariable Long id, @RequestBody Map<String, Object> body) {
        if (legacyEndpointRetired()) throw legacyRetired("PUT /adapters/{vendor}/interfaces/{id}");
        AdapterInterface iface = adapterInterfaceRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.interface.notFound")));
        if (!iface.getAdapterVendor().equals(vendor)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.vendorMismatch"));
        }
        if (body.get("httpMethod") != null) iface.setHttpMethod((String) body.get("httpMethod"));
        if (body.get("path") != null) iface.setPath((String) body.get("path"));
        if (body.get("interfaceName") != null) iface.setInterfaceName((String) body.get("interfaceName"));
        if (body.get("status") != null) iface.setStatus((String) body.get("status"));
        AdapterInterface saved = adapterInterfaceRepository.save(iface);
        return Result.ok(toInterfaceMap(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @DeleteMapping("/adapters/{vendor}/interfaces/{id}")
    public Result<Void> deleteInterface(@PathVariable String vendor, @PathVariable Long id) {
        if (legacyEndpointRetired()) throw legacyRetired("DELETE /adapters/{vendor}/interfaces/{id}");
        AdapterInterface iface = adapterInterfaceRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.interface.notFound")));
        if (!iface.getAdapterVendor().equals(vendor)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.vendorMismatch"));
        }
        adapterInterfaceRepository.delete(iface);
        return Result.ok(TraceContext.getOrCreate());
    }

    // ========== Atomic OMS Switch ==========

    @RequirePermission("ic:adapter:switch")
    @PostMapping("/adapters/switch")
    @Transactional
    public Result<Map<String, Object>> atomicSwitch(@RequestBody Map<String, Object> body) {
        if (legacyEndpointRetired()) throw legacyRetired("POST /adapters/switch");
        String fromVendor = (String) body.get("fromVendor");
        String toVendor = (String) body.get("toVendor");
        String reason = (String) body.get("reason");
        if (toVendor == null || toVendor.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.toVendor.required"));
        }
        Adapter target = adapterRepository.findByVendor(toVendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.targetAdapter.notFound", toVendor)));

        // 1. Record switch history
        OmsSwitchHistory history = new OmsSwitchHistory();
        history.setFromVendor(fromVendor);
        history.setToVendor(toVendor);
        history.setReason(reason);
        history.setOperatedBy(UserContext.get() != null ? UserContext.get().getUserId() : null);
        history.setSwitchedAt(LocalDateTime.now());
        omsSwitchHistoryRepository.save(history);

        // 2. Deactivate source
        if (fromVendor != null && !fromVendor.isBlank()) {
            Adapter source = adapterRepository.findByVendor(fromVendor).orElse(null);
            if (source != null) {
                source.setActive(false);
                source.setHealthStatus("DOWN");
                adapterRepository.save(source);
            }
        }

        // 3. Activate target
        target.setActive(true);
        target.setHealthStatus("UP");
        adapterRepository.save(target);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("fromVendor", fromVendor);
        result.put("toVendor", toVendor);
        return Result.ok(result, TraceContext.getOrCreate());
    }

    // ========== Reconciliation ==========

    @RequirePermission("ic:adapter:view")
    @GetMapping("/adapters/{vendor}/reconcile")
    public Result<List<Map<String, Object>>> reconcile(@PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size) {
        List<OrderEntity> orders = orderRepository.findAll(PageRequest.of(page, size)).getContent();
        List<OmsSyncRecord> syncRecords = omsSyncRecordRepository.findByVendor(vendor);
        Map<String, OmsSyncRecord> syncMap = syncRecords.stream()
                .collect(Collectors.toMap(OmsSyncRecord::getOrderNo, r -> r, (a, b) -> a));

        List<Map<String, Object>> inconsistencies = new ArrayList<>();
        for (OrderEntity order : orders) {
            OmsSyncRecord sync = syncMap.get(order.getOrderNo());
            boolean consistent = sync != null && ("SUCCESS".equals(sync.getStatus()) || "SYNCING".equals(sync.getStatus()));
            if (!consistent) {
                Map<String, Object> item = new HashMap<>();
                item.put("orderNo", order.getOrderNo());
                item.put("ceStatus", order.getStatus());
                item.put("omsStatus", sync != null ? sync.getStatus() : "NOT_SYNCED");
                item.put("syncType", sync != null ? sync.getSyncType() : "-");
                item.put("consistent", false);
                inconsistencies.add(item);
            }
        }
        return Result.ok(inconsistencies, TraceContext.getOrCreate());
    }

    // ========== Private helpers ==========

    private Map<String, Object> toSyncRecordMap(OmsSyncRecord r) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", r.getId());
        m.put("orderNo", r.getOrderNo());
        m.put("vendor", r.getVendor());
        m.put("syncType", r.getSyncType());
        m.put("status", r.getStatus());
        m.put("errorMessage", r.getErrorMessage());
        m.put("retryCount", r.getRetryCount());
        m.put("createdAt", r.getCreatedAt());
        m.put("updatedAt", r.getUpdatedAt());
        return m;
    }

    private Map<String, Object> toSwitchHistoryMap(OmsSwitchHistory h) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", h.getId());
        m.put("fromVendor", h.getFromVendor());
        m.put("toVendor", h.getToVendor());
        m.put("reason", h.getReason());
        m.put("operatedBy", h.getOperatedBy());
        m.put("switchedAt", h.getSwitchedAt());
        return m;
    }

    // ========== Legacy governance retirement (single source: Integration Runtime) ==========

    private static boolean legacyEndpointRetired() {
        return true;
    }

    private static ResponseStatusException legacyRetired(String endpoint) {
        return new ResponseStatusException(HttpStatus.GONE,
                "LEGACY_ENDPOINT_RETIRED: " + endpoint
                        + " is retired; connectors, OMS binding, switch history and availability are owned by "
                        + "Integration Runtime (/api/v1/integrations/*, /api/v1/inventory/*)");
    }

    private static boolean isPaymentAdapter(Adapter adapter) {
        if (adapter == null) return false;
        String type = adapter.getType() == null ? "" : adapter.getType().trim().toUpperCase();
        String vendor = adapter.getVendor() == null ? "" : adapter.getVendor().trim().toLowerCase();
        String owner = adapter.getOwnerTeam() == null ? "" : adapter.getOwnerTeam().trim().toUpperCase();
        return "PAY".equals(type) || "PAYMENT".equals(type)
                || vendor.startsWith("pay") || vendor.contains("payment") || vendor.contains("alipay")
                || vendor.contains("wechat") || vendor.contains("unionpay")
                || "PAYMENT".equals(owner) || "PAYMENT_RUNTIME".equals(owner);
    }

    private static void assertNotPaymentAdapter(Adapter adapter) {
        if (isPaymentAdapter(adapter)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "READ_ONLY: Payment Runtime connector '" + adapter.getVendor()
                            + "' is read-only in admin-bff; manage payment channels in Payment Runtime");
        }
    }
}
