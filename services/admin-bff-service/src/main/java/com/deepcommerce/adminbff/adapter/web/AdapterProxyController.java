package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.application.DataPermissionService;
import com.deepcommerce.adminbff.domain.adapter.*;
import com.deepcommerce.adminbff.domain.entity.OrderEntity;
import com.deepcommerce.adminbff.domain.entity.OrderRepository;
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
import java.nio.charset.StandardCharsets;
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
    private final DataPermissionService permissions;
    private final AuditService auditService;
    private final FieldMappingTransformer fieldMappingTransformer;
    private final ObjectMapper objectMapper;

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

    @RequirePermission("ic:adp:view")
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

    @RequirePermission("ic:adp:edit")
    @PostMapping("/adapters")
    public Result<Map<String, Object>> createAdapter(@RequestBody Map<String, Object> body) {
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

    @RequirePermission("ic:adp:edit")
    @DeleteMapping("/adapters/{vendor}")
    public Result<Void> deleteAdapter(@PathVariable String vendor) {
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.adapter.notFound", vendor)));
        adapterRepository.delete(adapter);
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:view")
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

    @RequirePermission("ic:adp:edit")
    @PutMapping("/adapters/{vendor}")
    public Result<Map<String, Object>> updateAdapter(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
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

    @RequirePermission("ic:adp:edit")
    @PostMapping("/adapters/{vendor}/heartbeat")
    public Result<Map<String, Object>> heartbeatAdapter(@PathVariable String vendor) {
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

    @RequirePermission("ic:adp:view")
    @GetMapping("/adapters/{vendor}/interfaces")
    public Result<PageResult<Map<String, Object>>> listAdapterInterfaces(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = adapterInterfaceRepository.findByAdapterVendor(vendor).stream()
                .map(this::toInterfaceMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:view")
    @GetMapping("/adapters/{vendor}/metrics")
    public Result<PageResult<Map<String, Object>>> listAdapterMetrics(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = adapterMetricRepository.findTop24ByAdapterVendorOrderByWindowStartDesc(vendor).stream()
                .map(this::toMetricMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:view")
    @GetMapping("/adapters/{vendor}/health-history")
    public Result<PageResult<Map<String, Object>>> listAdapterHealthHistory(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = adapterHealthCheckRepository.findTop30ByAdapterVendorOrderByCheckedAtDesc(vendor).stream()
                .map(this::toHealthMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:view")
    @GetMapping("/adapters/{vendor}/config-history")
    public Result<PageResult<Map<String, Object>>> listAdapterConfigHistory(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = adapterConfigHistoryRepository.findByAdapterVendorOrderByChangedAtDesc(vendor).stream()
                .map(this::toConfigHistoryMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:mon:view")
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

    @RequirePermission("ic:adp:view")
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

    @RequirePermission("ic:adp:edit")
    @PostMapping("/field-mappings")
    public Result<Map<String, Object>> saveFieldMapping(@RequestBody Map<String, Object> body) {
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

    @RequirePermission("ic:adp:edit")
    @DeleteMapping("/field-mappings/{id}")
    public Result<Void> deleteFieldMapping(@PathVariable Long id) {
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

    @RequirePermission("ic:mon:view")
    @GetMapping("/call-logs")
    public Result<PageResult<Map<String, Object>>> listCallLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = callLogRepository.findTop50ByOrderByCreatedAtDesc().stream()
                .map(this::toCallLogMap)
                .collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:mon:view")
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
                                                       @RequestParam(defaultValue = "10") int size) {
        log.warn("After-sales endpoint not yet implemented - returning empty");
        return Result.ok(Map.of("data", List.of(), "total", 0, "page", page, "size", size), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/reservations")
    public Result<PageResult<Map<String, Object>>> listReservations(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        log.warn("Reservations endpoint not yet implemented - returning empty");
        return Result.ok(paginate(List.of(), page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:view")
    @GetMapping("/notification-templates")
    public Result<PageResult<Map<String, Object>>> listNotificationTemplates(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        log.warn("Notification-template endpoint not yet implemented - returning empty");
        return Result.ok(paginate(List.of(), page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:edit")
    @PostMapping("/notification-templates")
    public Result<Map<String, Object>> saveNotificationTemplate(@RequestBody Map<String, Object> body) {
        log.warn("Notification-template save endpoint not yet implemented");
        return Result.ok(body, TraceContext.getOrCreate());
    }

    // ========== OMS Sync Records ==========

    @RequirePermission("ic:adp:view")
    @GetMapping("/adapters/{vendor}/sync-records")
    public Result<PageResult<Map<String, Object>>> listSyncRecords(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        if (page < 0 || size < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page");
        var channels = authorizedChannels();
        if (channels.isEmpty()) return Result.ok(paginate(List.of(), page, size), TraceContext.getOrCreate());
        var records = omsSyncRecordRepository.visibleRecords(vendor, channels, PageRequest.of(page, size));
        return Result.ok(PageResult.of(records.map(this::toSyncRecordMap)), TraceContext.getOrCreate());
    }

    private List<byte[]> authorizedChannels() {
        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getChannelScope() == null) return List.of();
        return ctx.getChannelScope().stream().filter(permissions::canAccessChannel)
                .map(channel -> channel.getBytes(StandardCharsets.UTF_8)).toList();
    }

    @RequirePermission("ic:adp:view")
    @GetMapping("/adapters/sync-summary/{vendor}")
    public Result<Map<String, Object>> syncSummary(@PathVariable String vendor) {
        var channels = authorizedChannels();
        Map<String, Long> counts = new HashMap<>();
        if (!channels.isEmpty()) {
            for (var row : omsSyncRecordRepository.visibleCounts(vendor, channels)) {
                counts.put(row.getStatus(), row.getTotal());
            }
        }
        Map<String, Object> summary = new HashMap<>();
        long total = 0;
        for (String status : List.of("PENDING", "SYNCING", "FAILED", "SUCCESS", "RETRYING")) {
            long count = counts.getOrDefault(status, 0L);
            summary.put(status.toLowerCase(Locale.ROOT), count);
            total += count;
        }
        summary.put("total", total);
        return Result.ok(summary, TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:edit")
    @PostMapping("/adapters/{vendor}/sync-records")
    public Result<Map<String, Object>> createSyncRecord(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        return enqueueSync(vendor, body, "ORDER_PUSH");
    }

    private Result<Map<String, Object>> enqueueSync(String vendor, Map<String, Object> body, String defaultType) {
        String orderNo = scopedOrder(body).getOrderNo();
        // A manual request is not evidence of an external outcome.
        if (!"PENDING".equals(body.getOrDefault("status", "PENDING"))
                || body.get("errorMessage") != null || !Integer.valueOf(0).equals(body.getOrDefault("retryCount", 0))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid initial sync state");
        }
        if (!(body.getOrDefault("syncType", defaultType) instanceof String type) || type.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid sync type");
        }
        OmsSyncRecord record = new OmsSyncRecord();
        record.setVendor(vendor);
        record.setOrderNo(orderNo);
        record.setSyncType(type);
        record.setStatus("PENDING");
        record.setRetryCount(0);
        omsSyncRecordRepository.save(record);
        return Result.ok(toSyncRecordMap(record), TraceContext.getOrCreate());
    }

    // ========== OMS Switch History ==========

    @RequirePermission("ic:adp:view")
    @GetMapping("/adapters/switch-history")
    public Result<PageResult<Map<String, Object>>> listSwitchHistory(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = omsSwitchHistoryRepository.findTop20ByOrderBySwitchedAtDesc().stream()
                .map(this::toSwitchHistoryMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:edit")
    @PostMapping("/adapters/switch-history")
    public Result<Map<String, Object>> recordSwitch(@RequestBody Map<String, Object> body) {
        OmsSwitchHistory history = new OmsSwitchHistory();
        history.setFromVendor((String) body.get("fromVendor"));
        history.setToVendor((String) body.get("toVendor"));
        history.setReason((String) body.get("reason"));
        history.setOperatedBy((String) body.getOrDefault("operatedBy", "system"));
        omsSwitchHistoryRepository.save(history);
        return Result.ok(toSwitchHistoryMap(history), TraceContext.getOrCreate());
    }

    // ========== Interface Test ==========

    @RequirePermission("ic:adp:edit")
    @PostMapping("/adapters/{vendor}/test-interface")
    public Result<Map<String, Object>> testInterface(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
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

    private OrderEntity scopedOrder(Map<String, Object> body) {
        if (!(body.get("orderNo") instanceof String orderNo) || orderNo.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.orderNo.required"));
        }
        return visibleOrder(orderNo).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.order.notFoundByNo", orderNo)));
    }

    private Optional<OrderEntity> visibleOrder(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) return Optional.empty();
        return orderRepository.findByOrderNo(orderNo)
                .filter(order -> orderNo.equals(order.getOrderNo()))
                .filter(order -> permissions.canAccessChannel(order.getChannel()));
    }

    // ========== OMS Handoff (real order push) ==========

    @RequirePermission("ic:adp:edit")
    @PostMapping("/adapters/{vendor}/handoff")
    @Transactional
    public Result<Map<String, Object>> handoffOrder(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        OrderEntity order = scopedOrder(body);
        String orderNo = order.getOrderNo();
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.adapter.notFound", vendor)));
        String baseUrl = adapter.getEndpointUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.endpointNotConfigured"));
        }

        Map<String, Object> sourceMap = new LinkedHashMap<>();
        sourceMap.put("orderNo", order.getOrderNo());
        sourceMap.put("status", order.getStatus());
        sourceMap.put("totalAmount", order.getTotalAmount());
        sourceMap.put("currency", order.getCurrency());
        sourceMap.put("customerId", order.getCustomerId());
        sourceMap.put("channel", order.getChannel());
        sourceMap.put("createdAt", order.getCreatedAt() != null ? order.getCreatedAt().toString() : null);

        // Load field mappings
        List<FieldMapping> mappings = fieldMappingRepository.findByVendor(vendor).stream()
                .filter(fm -> Boolean.TRUE.equals(fm.getActive()))
                .sorted(Comparator.comparingInt(fm -> fm.getSortOrder() != null ? fm.getSortOrder() : 0))
                .collect(Collectors.toList());

        // Transform CE -> OMS
        Map<String, Object> targetMap = fieldMappingTransformer.transform(sourceMap, mappings);
        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(targetMap);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, msg("error.serializeOrderFailed"));
        }

        // Determine endpoint from interface contract (prefer "handoff" interface)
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

        // Record sync record
        OmsSyncRecord syncRecord = new OmsSyncRecord();
        syncRecord.setVendor(vendor);
        syncRecord.setOrderNo(orderNo);
        syncRecord.setSyncType("ORDER_PUSH");
        syncRecord.setStatus(success ? "SUCCESS" : "FAILED");
        syncRecord.setErrorMessage(success ? null : responseBody);
        syncRecord.setRetryCount(0);
        omsSyncRecordRepository.save(syncRecord);

        Map<String, Object> result = new HashMap<>();
        result.put("success", success);
        result.put("statusCode", statusCode);
        result.put("durationMs", duration);
        result.put("orderNo", orderNo);
        result.put("vendor", vendor);
        result.put("responseBody", responseBody.length() > 2000 ? responseBody.substring(0, 2000) : responseBody);
        result.put("mappingApplied", !mappings.isEmpty());
        result.put("syncRecordId", syncRecord.getId());
        return Result.ok(result, TraceContext.getOrCreate());
    }

    // ========== OMS Cancel (compensation) ==========

    @RequirePermission("ic:adp:edit")
    @PostMapping("/adapters/{vendor}/cancel")
    @Transactional
    public Result<Map<String, Object>> cancelOrder(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        String orderNo = scopedOrder(body).getOrderNo();
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.adapter.notFound", vendor)));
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

        if (success) {
            for (OmsSyncRecord record : omsSyncRecordRepository.findByVendor(vendor)) {
                if (!vendor.equals(record.getVendor()) || !orderNo.equals(record.getOrderNo())) continue;
                record.setStatus("CANCELLED");
                record.setUpdatedAt(LocalDateTime.now());
                omsSyncRecordRepository.save(record);
            }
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

    @RequirePermission("ic:adp:edit")
    @PostMapping("/adapters/{vendor}/sync-retry/{id}")
    public Result<Map<String, Object>> retrySyncRecord(@PathVariable String vendor, @PathVariable Long id) {
        OmsSyncRecord record = omsSyncRecordRepository.findById(id)
                .filter(row -> vendor.equals(row.getVendor()))
                .filter(row -> visibleOrder(row.getOrderNo()).isPresent())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.crm.syncRecordNotFound")));
        record.setStatus("PENDING");
        record.setRetryCount(record.getRetryCount() != null ? record.getRetryCount() + 1 : 1);
        record.setErrorMessage(null);
        record.setUpdatedAt(LocalDateTime.now());
        omsSyncRecordRepository.save(record);
        return Result.ok(toSyncRecordMap(record), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:edit")
    @PostMapping("/adapters/{vendor}/sync-trigger")
    public Result<Map<String, Object>> triggerSync(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        return enqueueSync(vendor, body, "MANUAL_TRIGGER");
    }

    // ========== Interface Contract CRUD ==========

    @RequirePermission("ic:adp:edit")
    @PostMapping("/adapters/{vendor}/interfaces")
    public Result<Map<String, Object>> createInterface(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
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

    @RequirePermission("ic:adp:edit")
    @PutMapping("/adapters/{vendor}/interfaces/{id}")
    public Result<Map<String, Object>> updateInterface(@PathVariable String vendor, @PathVariable Long id, @RequestBody Map<String, Object> body) {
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

    @RequirePermission("ic:adp:edit")
    @DeleteMapping("/adapters/{vendor}/interfaces/{id}")
    public Result<Void> deleteInterface(@PathVariable String vendor, @PathVariable Long id) {
        AdapterInterface iface = adapterInterfaceRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.interface.notFound")));
        if (!iface.getAdapterVendor().equals(vendor)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.vendorMismatch"));
        }
        adapterInterfaceRepository.delete(iface);
        return Result.ok(TraceContext.getOrCreate());
    }

    // ========== Atomic OMS Switch ==========

    @RequirePermission("ic:adp:edit")
    @PostMapping("/adapters/switch")
    @Transactional
    public Result<Map<String, Object>> atomicSwitch(@RequestBody Map<String, Object> body) {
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

    @RequirePermission("ic:adp:view")
    @GetMapping("/adapters/{vendor}/reconcile")
    public Result<List<Map<String, Object>>> reconcile(@PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size) {
        if (page < 0 || size < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page");
        var channels = authorizedChannels();
        if (channels.isEmpty()) return Result.ok(List.of(), TraceContext.getOrCreate());
        var orders = orderRepository.visibleForReconciliation(channels, PageRequest.of(page, size));
        if (orders.isEmpty()) return Result.ok(List.of(), TraceContext.getOrCreate());
        var numbers = orders.stream().map(OrderEntity::getOrderNo).toList();
        Map<String, OmsSyncRecord> syncMap = omsSyncRecordRepository
                .findByVendorAndOrderNoInOrderByCreatedAtDescIdDesc(vendor, numbers).stream()
                .filter(row -> vendor.equals(row.getVendor()))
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
}
