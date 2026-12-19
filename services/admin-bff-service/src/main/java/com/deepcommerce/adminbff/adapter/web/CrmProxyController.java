package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.domain.adapter.*;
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
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * CRM 接入代理控制器 — 提供 CRM 适配器的全生命周期管理。
 *
 * <p>功能：
 * <ul>
 *   <li>接口测试（字段映射双向转换）</li>
 *   <li>联系人同步（CE → CRM）</li>
 *   <li>标签管理（add/remove/query）</li>
 *   <li>营销活动触发</li>
 *   <li>行为事件追踪</li>
 *   <li>同步记录查询与对账</li>
 *   <li>分群/标签定义 CRUD</li>
 * </ul>
 */
@Slf4j
@RestController
@RequestMapping("/admin/api/v1")
@RequiredArgsConstructor
public class CrmProxyController {

    private final MessageSource messageSource;
    private final AdapterRepository adapterRepository;
    private final FieldMappingRepository fieldMappingRepository;
    private final CallLogRepository callLogRepository;
    private final CrmSyncRecordRepository crmSyncRecordRepository;
    private final CrmSegmentRepository crmSegmentRepository;
    private final AdapterInterfaceRepository adapterInterfaceRepository;
    private final FieldMappingTransformer fieldMappingTransformer;
    private final ObjectMapper objectMapper;

    private String msg(String code, Object... args) {
        return messageSource.getMessage(code, args, LocaleContextHolder.getLocale());
    }

    private <T> PageResult<T> paginate(List<T> list, int page, int size) {
        int from = page * size;
        int to = Math.min(from + size, list.size());
        List<T> data = from < list.size() ? list.subList(from, to) : List.of();
        return new PageResult<>(data, list.size(), page, size, (long) to < list.size());
    }

    // ========== CRM Interface Test (with field mapping) ==========

    @RequirePermission("ic:adapter:config")
    @PostMapping("/crm/{vendor}/test-interface")
    public Result<Map<String, Object>> testInterface(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.crm.adapterNotFound", vendor)));
        String baseUrl = adapter.getEndpointUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.endpointNotConfigured"));
        }
        String path = (String) body.get("path");
        String method = ((String) body.getOrDefault("httpMethod", "GET")).toUpperCase();
        String fullUrl = baseUrl.endsWith("/") ? baseUrl + (path.startsWith("/") ? path.substring(1) : path)
                : baseUrl + (path.startsWith("/") ? path : "/" + path);

        // Load active field mappings
        List<FieldMapping> mappings = fieldMappingRepository.findByVendor(vendor).stream()
                .filter(fm -> Boolean.TRUE.equals(fm.getActive()))
                .sorted(Comparator.comparingInt(fm -> fm.getSortOrder() != null ? fm.getSortOrder() : 0))
                .collect(Collectors.toList());

        // Transform request (CE -> CRM)
        String originalRequestBody = body.get("requestBody") != null ? body.get("requestBody").toString() : "";
        String transformedRequestBody = originalRequestBody;
        if (!mappings.isEmpty() && !originalRequestBody.isBlank()) {
            try {
                Map<String, Object> sourceMap = objectMapper.readValue(originalRequestBody, Map.class);
                Map<String, Object> transformedMap = fieldMappingTransformer.transform(sourceMap, mappings);
                transformedRequestBody = objectMapper.writeValueAsString(transformedMap);
            } catch (Exception e) {
                log.warn("CRM field mapping transform failed for {}: {}", vendor, e.getMessage());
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
            log.warn("CRM interface test failed for {}: {}", vendor, e.getMessage());
            responseBody = e.getMessage();
        }
        long duration = System.currentTimeMillis() - start;

        // Reverse-transform response (CRM -> CE)
        String displayResponseBody = responseBody;
        if (!mappings.isEmpty() && !responseBody.isBlank() && success) {
            try {
                Map<String, Object> respMap = objectMapper.readValue(responseBody, Map.class);
                Map<String, Object> reversedMap = fieldMappingTransformer.reverseTransform(respMap, mappings);
                displayResponseBody = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(reversedMap);
            } catch (Exception e) {
                log.warn("CRM field mapping reverse-transform failed for {}: {}", vendor, e.getMessage());
            }
        }

        // Record call log
        CallLog callLog = new CallLog();
        callLog.setAdapterVendor(vendor);
        callLog.setAdapterType("CRM");
        callLog.setMethod(method + " " + path);
        callLog.setStatus(success ? "SUCCESS" : "FAILED");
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

    // ========== Contact Sync (CE -> CRM) ==========

    /**
     * Internal reusable contact sync logic. Performs HTTP call, records call log,
     * and returns the result without creating a sync record (caller decides).
     */
    private SyncResult performContactSync(String vendor, String customerId, Map<String, Object> profile) {
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.crm.adapterNotFound", vendor)));
        String baseUrl = adapter.getEndpointUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.endpointNotConfigured"));
        }

        List<FieldMapping> mappings = fieldMappingRepository.findByVendor(vendor).stream()
                .filter(fm -> Boolean.TRUE.equals(fm.getActive()))
                .sorted(Comparator.comparingInt(fm -> fm.getSortOrder() != null ? fm.getSortOrder() : 0))
                .collect(Collectors.toList());

        Map<String, Object> targetProfile = fieldMappingTransformer.transform(profile, mappings);
        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(targetProfile);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, msg("error.crm.serializeContactFailed"));
        }

        Endpoint ep = resolveEndpoint(vendor, "syncContact", Map.of("customerId", customerId));
        String path = ep.path();
        String method = ep.method();
        String fullUrl = baseUrl.endsWith("/") ? baseUrl + (path.startsWith("/") ? path.substring(1) : path)
                : baseUrl + (path.startsWith("/") ? path : "/" + path);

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
            log.warn("CRM syncContact failed for {} customer {}: {}", vendor, customerId, e.getMessage());
            responseBody = e.getMessage();
        }
        long duration = System.currentTimeMillis() - start;

        recordCallLog(vendor, "POST /rest/contacts/" + customerId, success, duration,
                requestBody, responseBody, success ? null : responseBody);

        return new SyncResult(success, statusCode, duration, responseBody, !mappings.isEmpty());
    }

    private record SyncResult(boolean success, int statusCode, long durationMs, String responseBody, boolean mappingApplied) {}

    @RequirePermission("ic:adapter:config")
    @PostMapping("/crm/{vendor}/sync-contact")
    @Transactional
    public Result<Map<String, Object>> syncContact(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        String customerId = (String) body.get("customerId");
        if (customerId == null || customerId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.customerIdRequired"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> profile = body.get("profile") instanceof Map ? (Map<String, Object>) body.get("profile") : new LinkedHashMap<>(body);
        profile.remove("customerId");

        SyncResult sr = performContactSync(vendor, customerId, profile);

        CrmSyncRecord syncRecord = new CrmSyncRecord();
        syncRecord.setVendor(vendor);
        syncRecord.setCustomerId(customerId);
        syncRecord.setSyncType("CONTACT_SYNC");
        syncRecord.setDirection("CE_TO_CRM");
        syncRecord.setStatus(sr.success() ? "SUCCESS" : "FAILED");
        syncRecord.setErrorMessage(sr.success() ? null : sr.responseBody());
        syncRecord.setRetryCount(0);
        syncRecord.setPayload(sr.responseBody().length() > 2000 ? sr.responseBody().substring(0, 2000) : sr.responseBody());
        crmSyncRecordRepository.save(syncRecord);

        Map<String, Object> result = new HashMap<>();
        result.put("success", sr.success());
        result.put("statusCode", sr.statusCode());
        result.put("durationMs", sr.durationMs());
        result.put("customerId", customerId);
        result.put("vendor", vendor);
        result.put("mappingApplied", sr.mappingApplied());
        result.put("syncRecordId", syncRecord.getId());
        return Result.ok(result, TraceContext.getOrCreate());
    }

    // ========== Tag Management ==========

    @RequirePermission("ic:adapter:config")
    @PostMapping("/crm/{vendor}/contacts/{customerId}/tags")
    @Transactional
    public Result<Map<String, Object>> addTags(@PathVariable String vendor, @PathVariable String customerId,
                                                @RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        List<String> tags = body.get("tags") instanceof List ? (List<String>) body.get("tags") : List.of();
        if (tags.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.tagsRequired"));
        }
        return doTagOperation(vendor, customerId, "ADD_TAGS", tags);
    }

    @RequirePermission("ic:adapter:config")
    @PostMapping("/crm/{vendor}/contacts/{customerId}/tags/remove")
    @Transactional
    public Result<Map<String, Object>> removeTags(@PathVariable String vendor, @PathVariable String customerId,
                                                   @RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        List<String> tags = body.get("tags") instanceof List ? (List<String>) body.get("tags") : List.of();
        if (tags.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.tagsRequired"));
        }
        return doTagOperation(vendor, customerId, "REMOVE_TAGS", tags);
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/crm/{vendor}/contacts/{customerId}/tags")
    public Result<Map<String, Object>> queryTags(@PathVariable String vendor, @PathVariable String customerId) {
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.crm.adapterNotFound", vendor)));
        String baseUrl = adapter.getEndpointUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.endpointNotConfigured"));
        }
        Endpoint ep = resolveEndpoint(vendor, "queryTags", Map.of("customerId", customerId));
        String path = ep.path();
        String method = ep.method();
        String fullUrl = baseUrl.endsWith("/") ? baseUrl + (path.startsWith("/") ? path.substring(1) : path)
                : baseUrl + (path.startsWith("/") ? path : "/" + path);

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
            statusCode = conn.getResponseCode();
            try (var is = statusCode < 400 ? conn.getInputStream() : conn.getErrorStream()) {
                if (is != null) responseBody = new String(is.readAllBytes());
            }
            success = statusCode >= 200 && statusCode < 300;
        } catch (Exception e) {
            log.warn("CRM queryTags failed for {} customer {}: {}", vendor, customerId, e.getMessage());
            responseBody = e.getMessage();
        }
        long duration = System.currentTimeMillis() - start;

        recordCallLog(vendor, "GET " + path, success, duration, "", responseBody, success ? null : responseBody);

        Map<String, Object> result = new HashMap<>();
        result.put("success", success);
        result.put("statusCode", statusCode);
        result.put("durationMs", duration);
        if (success && !responseBody.isBlank()) {
            try {
                result.put("data", objectMapper.readValue(responseBody, Map.class));
            } catch (Exception e) {
                result.put("rawResponse", responseBody);
            }
        } else {
            result.put("error", responseBody);
        }
        return Result.ok(result, TraceContext.getOrCreate());
    }

    private Result<Map<String, Object>> doTagOperation(String vendor, String customerId, String operation, List<String> tags) {
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.crm.adapterNotFound", vendor)));
        String baseUrl = adapter.getEndpointUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.endpointNotConfigured"));
        }
        String interfaceCode = "REMOVE_TAGS".equals(operation) ? "removeTags" : "addTags";
        Endpoint ep = resolveEndpoint(vendor, interfaceCode, Map.of("customerId", customerId));
        String path = ep.path();
        String method = ep.method();
        String fullUrl = baseUrl.endsWith("/") ? baseUrl + (path.startsWith("/") ? path.substring(1) : path)
                : baseUrl + (path.startsWith("/") ? path : "/" + path);

        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(Map.of("tags", tags));
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, msg("error.crm.serializeTagFailed"));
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
            log.warn("CRM {} failed for {} customer {}: {}", operation, vendor, customerId, e.getMessage());
            responseBody = e.getMessage();
        }
        long duration = System.currentTimeMillis() - start;

        recordCallLog(vendor, "POST " + path, success, duration, requestBody, responseBody, success ? null : responseBody);

        // Record sync record
        CrmSyncRecord syncRecord = new CrmSyncRecord();
        syncRecord.setVendor(vendor);
        syncRecord.setCustomerId(customerId);
        syncRecord.setSyncType("TAG_SYNC");
        syncRecord.setDirection("CE_TO_CRM");
        syncRecord.setStatus(success ? "SUCCESS" : "FAILED");
        syncRecord.setErrorMessage(success ? null : responseBody);
        syncRecord.setRetryCount(0);
        syncRecord.setPayload(requestBody.length() > 2000 ? requestBody.substring(0, 2000) : requestBody);
        crmSyncRecordRepository.save(syncRecord);

        Map<String, Object> result = new HashMap<>();
        result.put("success", success);
        result.put("statusCode", statusCode);
        result.put("durationMs", duration);
        result.put("customerId", customerId);
        result.put("operation", operation);
        result.put("tags", tags);
        result.put("syncRecordId", syncRecord.getId());
        return Result.ok(result, TraceContext.getOrCreate());
    }

    // ========== Campaign / Marketing ==========

    @RequirePermission("ic:adapter:config")
    @PostMapping("/crm/{vendor}/campaigns/{campaignId}/send")
    @Transactional
    public Result<Map<String, Object>> sendCampaign(@PathVariable String vendor, @PathVariable String campaignId,
                                                     @RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        List<String> customerIds = body.get("customerIds") instanceof List ? (List<String>) body.get("customerIds") : List.of();
        if (customerIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.customerIdsRequired"));
        }
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.crm.adapterNotFound", vendor)));
        String baseUrl = adapter.getEndpointUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.endpointNotConfigured"));
        }

        Endpoint ep = resolveEndpoint(vendor, "sendCampaign", Map.of("campaignId", campaignId));
        String path = ep.path();
        String method = ep.method();
        String fullUrl = baseUrl.endsWith("/") ? baseUrl + (path.startsWith("/") ? path.substring(1) : path)
                : baseUrl + (path.startsWith("/") ? path : "/" + path);

        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(Map.of(
                    "recipients", customerIds,
                    "content", body.getOrDefault("content", Map.of())
            ));
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, msg("error.crm.serializeCampaignFailed"));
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
            log.warn("CRM sendCampaign failed for {} campaign {}: {}", vendor, campaignId, e.getMessage());
            responseBody = e.getMessage();
        }
        long duration = System.currentTimeMillis() - start;

        recordCallLog(vendor, "POST " + path, success, duration, requestBody, responseBody, success ? null : responseBody);

        // Record sync record per customer
        for (String customerId : customerIds) {
            CrmSyncRecord syncRecord = new CrmSyncRecord();
            syncRecord.setVendor(vendor);
            syncRecord.setCustomerId(customerId);
            syncRecord.setSyncType("CAMPAIGN_SEND");
            syncRecord.setDirection("CE_TO_CRM");
            syncRecord.setStatus(success ? "SUCCESS" : "FAILED");
            syncRecord.setErrorMessage(success ? null : responseBody);
            syncRecord.setRetryCount(0);
            syncRecord.setPayload(requestBody.length() > 2000 ? requestBody.substring(0, 2000) : requestBody);
            crmSyncRecordRepository.save(syncRecord);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("success", success);
        result.put("statusCode", statusCode);
        result.put("durationMs", duration);
        result.put("campaignId", campaignId);
        result.put("recipientCount", customerIds.size());
        return Result.ok(result, TraceContext.getOrCreate());
    }

    // ========== Event Tracking ==========

    @RequirePermission("ic:adapter:config")
    @PostMapping("/crm/{vendor}/track-event")
    @Transactional
    public Result<Map<String, Object>> trackEvent(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        String customerId = (String) body.get("customerId");
        String eventType = (String) body.get("eventType");
        if (customerId == null || customerId.isBlank() || eventType == null || eventType.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.customerIdAndEventTypeRequired"));
        }
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.crm.adapterNotFound", vendor)));
        String baseUrl = adapter.getEndpointUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.endpointNotConfigured"));
        }

        Endpoint ep = resolveEndpoint(vendor, "trackEvent", null);
        String path = ep.path();
        String method = ep.method();
        String fullUrl = baseUrl.endsWith("/") ? baseUrl + (path.startsWith("/") ? path.substring(1) : path)
                : baseUrl + (path.startsWith("/") ? path : "/" + path);

        @SuppressWarnings("unchecked")
        Map<String, Object> properties = body.get("properties") instanceof Map ? (Map<String, Object>) body.get("properties") : Map.of();
        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(Map.of(
                    "customerId", customerId,
                    "eventType", eventType,
                    "properties", properties,
                    "timestamp", java.time.Instant.now().toString()
            ));
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, msg("error.crm.serializeEventFailed"));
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
            log.warn("CRM trackEvent failed for {} customer {} event {}: {}", vendor, customerId, eventType, e.getMessage());
            responseBody = e.getMessage();
        }
        long duration = System.currentTimeMillis() - start;

        recordCallLog(vendor, "POST " + path, success, duration, requestBody, responseBody, success ? null : responseBody);

        // Record sync record
        CrmSyncRecord syncRecord = new CrmSyncRecord();
        syncRecord.setVendor(vendor);
        syncRecord.setCustomerId(customerId);
        syncRecord.setSyncType("EVENT_SYNC");
        syncRecord.setDirection("CE_TO_CRM");
        syncRecord.setStatus(success ? "SUCCESS" : "FAILED");
        syncRecord.setErrorMessage(success ? null : responseBody);
        syncRecord.setRetryCount(0);
        syncRecord.setPayload(requestBody.length() > 2000 ? requestBody.substring(0, 2000) : requestBody);
        crmSyncRecordRepository.save(syncRecord);

        Map<String, Object> result = new HashMap<>();
        result.put("success", success);
        result.put("statusCode", statusCode);
        result.put("durationMs", duration);
        result.put("customerId", customerId);
        result.put("eventType", eventType);
        result.put("syncRecordId", syncRecord.getId());
        return Result.ok(result, TraceContext.getOrCreate());
    }

    // ========== Product Sync (CE -> CRM) ==========

    @RequirePermission("ic:adapter:config")
    @PostMapping("/crm/{vendor}/sync-product")
    @Transactional
    public Result<Map<String, Object>> syncProduct(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        String sku = (String) body.get("sku");
        if (sku == null || sku.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.skuRequired"));
        }
        Adapter adapter = adapterRepository.findByVendor(vendor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.crm.adapterNotFound", vendor)));
        String baseUrl = adapter.getEndpointUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.endpointNotConfigured"));
        }

        List<FieldMapping> mappings = fieldMappingRepository.findByVendor(vendor).stream()
                .filter(fm -> Boolean.TRUE.equals(fm.getActive()))
                .sorted(Comparator.comparingInt(fm -> fm.getSortOrder() != null ? fm.getSortOrder() : 0))
                .collect(Collectors.toList());

        Map<String, Object> targetBody = fieldMappingTransformer.transform(body, mappings);
        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(targetBody);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, msg("error.crm.serializeProductFailed"));
        }

        Endpoint ep = resolveEndpoint(vendor, "syncProduct", Map.of("sku", sku));
        String path = ep.path();
        String method = ep.method();
        String fullUrl = baseUrl.endsWith("/") ? baseUrl + (path.startsWith("/") ? path.substring(1) : path)
                : baseUrl + (path.startsWith("/") ? path : "/" + path);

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
            log.warn("CRM syncProduct failed for {} sku {}: {}", vendor, sku, e.getMessage());
            responseBody = e.getMessage();
        }
        long duration = System.currentTimeMillis() - start;

        recordCallLog(vendor, "POST " + path, success, duration, requestBody, responseBody, success ? null : responseBody);

        CrmSyncRecord syncRecord = new CrmSyncRecord();
        syncRecord.setVendor(vendor);
        syncRecord.setSku(sku);
        syncRecord.setSyncType("PRODUCT_SYNC");
        syncRecord.setDirection("CE_TO_CRM");
        syncRecord.setStatus(success ? "SUCCESS" : "FAILED");
        syncRecord.setErrorMessage(success ? null : responseBody);
        syncRecord.setRetryCount(0);
        syncRecord.setPayload(requestBody.length() > 2000 ? requestBody.substring(0, 2000) : requestBody);
        crmSyncRecordRepository.save(syncRecord);

        Map<String, Object> result = new HashMap<>();
        result.put("success", success);
        result.put("statusCode", statusCode);
        result.put("durationMs", duration);
        result.put("sku", sku);
        result.put("mappingApplied", !mappings.isEmpty());
        result.put("syncRecordId", syncRecord.getId());
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/crm/{vendor}/sync-records/product/{sku}")
    public Result<List<Map<String, Object>>> listProductSyncRecords(
            @PathVariable String vendor, @PathVariable String sku) {
        List<Map<String, Object>> list = crmSyncRecordRepository.findBySkuOrderByCreatedAtDesc(sku).stream()
                .filter(r -> r.getVendor().equals(vendor) && "PRODUCT_SYNC".equals(r.getSyncType()))
                .map(this::toSyncRecordMap).collect(Collectors.toList());
        return Result.ok(list, TraceContext.getOrCreate());
    }

    // ========== CRM Sync Records ==========

    @RequirePermission("ic:adapter:view")
    @GetMapping("/crm/{vendor}/sync-records")
    public Result<PageResult<Map<String, Object>>> listSyncRecords(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = crmSyncRecordRepository.findTop20ByVendorOrderByCreatedAtDesc(vendor).stream()
                .map(this::toSyncRecordMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/crm/sync-summary/{vendor}")
    public Result<Map<String, Object>> syncSummary(@PathVariable String vendor) {
        long pending = crmSyncRecordRepository.countByVendorAndStatus(vendor, "PENDING");
        long syncing = crmSyncRecordRepository.countByVendorAndStatus(vendor, "SYNCING");
        long failed = crmSyncRecordRepository.countByVendorAndStatus(vendor, "FAILED");
        long success = crmSyncRecordRepository.countByVendorAndStatus(vendor, "SUCCESS");
        long retrying = crmSyncRecordRepository.countByVendorAndStatus(vendor, "RETRYING");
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
    @PostMapping("/crm/{vendor}/sync-retry/{id}")
    @Transactional
    public Result<Map<String, Object>> retrySyncRecord(@PathVariable String vendor, @PathVariable Long id) {
        CrmSyncRecord record = crmSyncRecordRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.crm.syncRecordNotFound")));
        if (!record.getVendor().equals(vendor)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.vendorMismatch"));
        }
        record.setRetryCount(record.getRetryCount() != null ? record.getRetryCount() + 1 : 1);
        record.setUpdatedAt(LocalDateTime.now());

        // Real retry for CONTACT_SYNC using saved payload
        if ("CONTACT_SYNC".equals(record.getSyncType()) && record.getCustomerId() != null) {
            try {
                Map<String, Object> profile = record.getPayload() != null
                        ? objectMapper.readValue(record.getPayload(), Map.class)
                        : Map.of();
                SyncResult sr = performContactSync(vendor, record.getCustomerId(), profile);
                record.setStatus(sr.success() ? "SUCCESS" : "FAILED");
                record.setErrorMessage(sr.success() ? null : sr.responseBody());
            } catch (Exception e) {
                log.warn("CRM sync retry failed for vendor {} record {}: {}", vendor, id, e.getMessage());
                record.setStatus("FAILED");
                record.setErrorMessage(e.getMessage());
            }
        } else {
            // For other sync types, reset to PENDING (awaiting background processing)
            record.setStatus("PENDING");
            record.setErrorMessage(null);
        }

        crmSyncRecordRepository.save(record);
        return Result.ok(toSyncRecordMap(record), TraceContext.getOrCreate());
    }

    // ========== CRM Segments (Tag/Group definitions) ==========

    @RequirePermission("ic:adapter:view")
    @GetMapping("/crm/{vendor}/segments")
    public Result<PageResult<Map<String, Object>>> listSegments(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = crmSegmentRepository.findByVendorOrderByNameAsc(vendor).stream()
                .map(this::toSegmentMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @PostMapping("/crm/{vendor}/segments")
    public Result<Map<String, Object>> createSegment(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        CrmSegment segment = new CrmSegment();
        segment.setVendor(vendor);
        segment.setSegmentId((String) body.get("segmentId"));
        segment.setName((String) body.get("name"));
        segment.setDescription((String) body.get("description"));
        segment.setSegmentType((String) body.getOrDefault("segmentType", "TAG"));
        segment.setCriteria((String) body.get("criteria"));
        segment.setMemberCount(body.get("memberCount") != null ? ((Number) body.get("memberCount")).intValue() : 0);
        segment.setActive((Boolean) body.getOrDefault("active", true));
        CrmSegment saved = crmSegmentRepository.save(segment);
        return Result.ok(toSegmentMap(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @PutMapping("/crm/{vendor}/segments/{id}")
    public Result<Map<String, Object>> updateSegment(@PathVariable String vendor, @PathVariable Long id,
                                                      @RequestBody Map<String, Object> body) {
        CrmSegment segment = crmSegmentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.crm.segmentNotFound")));
        if (!segment.getVendor().equals(vendor)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.vendorMismatch"));
        }
        if (body.get("segmentId") != null) segment.setSegmentId((String) body.get("segmentId"));
        if (body.get("name") != null) segment.setName((String) body.get("name"));
        if (body.get("description") != null) segment.setDescription((String) body.get("description"));
        if (body.get("segmentType") != null) segment.setSegmentType((String) body.get("segmentType"));
        if (body.get("criteria") != null) segment.setCriteria((String) body.get("criteria"));
        if (body.get("memberCount") != null) segment.setMemberCount(((Number) body.get("memberCount")).intValue());
        if (body.containsKey("active")) segment.setActive((Boolean) body.get("active"));
        CrmSegment saved = crmSegmentRepository.save(segment);
        return Result.ok(toSegmentMap(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @DeleteMapping("/crm/{vendor}/segments/{id}")
    public Result<Void> deleteSegment(@PathVariable String vendor, @PathVariable Long id) {
        CrmSegment segment = crmSegmentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.crm.segmentNotFound")));
        if (!segment.getVendor().equals(vendor)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.crm.vendorMismatch"));
        }
        crmSegmentRepository.delete(segment);
        return Result.ok(TraceContext.getOrCreate());
    }

    // ========== Webhook Receiver ==========

    @RequirePermission("ic:adapter:config")
    @PostMapping("/crm/webhook/{vendor}")
    public Result<Map<String, Object>> receiveWebhook(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        log.info("[CRM Webhook] vendor={} event={}", vendor, body.get("eventType"));
        String eventType = (String) body.get("eventType");
        String customerId = (String) body.get("customerId");

        // Record webhook event as sync record
        CrmSyncRecord record = new CrmSyncRecord();
        record.setVendor(vendor);
        record.setCustomerId(customerId != null ? customerId : "UNKNOWN");
        record.setSyncType(eventType != null ? eventType : "WEBHOOK");
        record.setDirection("CRM_TO_CE");
        record.setStatus("RECEIVED");
        record.setPayload(body.toString().length() > 2000 ? body.toString().substring(0, 2000) : body.toString());
        record.setRetryCount(0);
        crmSyncRecordRepository.save(record);

        Map<String, Object> result = new HashMap<>();
        result.put("received", true);
        result.put("vendor", vendor);
        result.put("eventType", eventType);
        result.put("syncRecordId", record.getId());
        return Result.ok(result, TraceContext.getOrCreate());
    }

    // ========== Private helpers ==========

    private void recordCallLog(String vendor, String method, boolean success, long duration,
                                String requestBody, String responseBody, String errorMessage) {
        CallLog callLog = new CallLog();
        callLog.setAdapterVendor(vendor);
        callLog.setAdapterType("CRM");
        callLog.setMethod(method);
        callLog.setStatus(success ? "SUCCESS" : "FAILED");
        callLog.setDurationMs((int) duration);
        callLog.setRequestBody(requestBody != null && requestBody.length() > 2000 ? requestBody.substring(0, 2000) : requestBody);
        callLog.setResponseBody(responseBody != null && responseBody.length() > 2000 ? responseBody.substring(0, 2000) : responseBody);
        callLog.setErrorMessage(errorMessage);
        callLog.setCreatedAt(LocalDateTime.now());
        callLogRepository.save(callLog);
    }

    private Map<String, Object> toSyncRecordMap(CrmSyncRecord r) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", r.getId());
        m.put("customerId", r.getCustomerId());
        m.put("sku", r.getSku());
        m.put("vendor", r.getVendor());
        m.put("syncType", r.getSyncType());
        m.put("status", r.getStatus());
        m.put("direction", r.getDirection());
        m.put("errorMessage", r.getErrorMessage());
        m.put("retryCount", r.getRetryCount());
        m.put("createdAt", r.getCreatedAt());
        m.put("updatedAt", r.getUpdatedAt());
        return m;
    }

    private Map<String, Object> toSegmentMap(CrmSegment s) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", s.getId());
        m.put("vendor", s.getVendor());
        m.put("segmentId", s.getSegmentId());
        m.put("name", s.getName());
        m.put("description", s.getDescription());
        m.put("segmentType", s.getSegmentType());
        m.put("criteria", s.getCriteria());
        m.put("memberCount", s.getMemberCount());
        m.put("active", s.getActive());
        m.put("createdAt", s.getCreatedAt());
        m.put("updatedAt", s.getUpdatedAt());
        return m;
    }

    /**
     * 从接口契约中解析 endpoint。优先匹配 interfaceCode，fallback 到 path 包含关键字。
     * 支持替换 path 模板变量，如 {customerId}、{campaignId}。
     */
    private record Endpoint(String method, String path) {}

    private Endpoint resolveEndpoint(String vendor, String interfaceCode, Map<String, String> pathVars) {
        List<AdapterInterface> ifaces = adapterInterfaceRepository.findByAdapterVendor(vendor);
        Optional<AdapterInterface> matched = ifaces.stream()
                .filter(i -> interfaceCode.equals(i.getInterfaceCode()))
                .findFirst();
        if (matched.isEmpty()) {
            // Fallback: search by path containing interfaceCode keyword
            matched = ifaces.stream()
                    .filter(i -> i.getPath() != null && i.getPath().toLowerCase().contains(interfaceCode.toLowerCase()))
                    .findFirst();
        }
        if (matched.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    msg("error.crm.interfaceContractNotFound", interfaceCode, vendor));
        }
        String path = matched.get().getPath();
        String method = matched.get().getHttpMethod() != null ? matched.get().getHttpMethod() : "POST";
        if (pathVars != null) {
            for (Map.Entry<String, String> entry : pathVars.entrySet()) {
                path = path.replace("{" + entry.getKey() + "}", entry.getValue());
            }
        }
        return new Endpoint(method, path);
    }
}
