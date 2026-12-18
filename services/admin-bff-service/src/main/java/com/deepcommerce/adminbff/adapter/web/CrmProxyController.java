package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.domain.adapter.*;
import com.deepcommerce.adminbff.application.AdapterDiagnostics;
import com.deepcommerce.adminbff.application.CrmSyncService;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.stream.Collectors;

/**
 * CRM 接入代理控制器 — 提供 CRM 适配器的全生命周期管理。
 *
 * <p>功能：
 * <ul>
 *   <li>按授权计划执行接口诊断</li>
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
    private final CrmSyncRecordRepository crmSyncRecordRepository;
    private final CrmSegmentRepository crmSegmentRepository;
    private final AdapterDiagnostics diagnostics;
    private final CrmSyncService syncs;

    private String msg(String code, Object... args) {
        return messageSource.getMessage(code, args, LocaleContextHolder.getLocale());
    }

    private <T> PageResult<T> paginate(List<T> list, int page, int size) {
        int from = page * size;
        int to = Math.min(from + size, list.size());
        List<T> data = from < list.size() ? list.subList(from, to) : List.of();
        return new PageResult<>(data, list.size(), page, size, (long) to < list.size());
    }

    // ========== CRM diagnostics ==========

    @RequirePermission("ic:adp:edit")
    @PostMapping("/crm/{vendor}/test-interface")
    public Result<Map<String, Object>> testInterface(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        return Result.ok(diagnostics.run(AdapterDiagnostics.Family.CRM, vendor, body), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:edit")
    @PostMapping("/crm/{vendor}/sync-contact")
    public Result<Map<String, Object>> syncContact(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        return Result.ok(syncs.contact(vendor, body), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:edit")
    @PostMapping("/crm/{vendor}/contacts/{customerId}/tags")
    public Result<Map<String, Object>> addTags(@PathVariable String vendor, @PathVariable String customerId,
                                               @RequestBody Map<String, Object> body) {
        return Result.ok(syncs.changeTags(vendor, customerId, body, false), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:edit")
    @PostMapping("/crm/{vendor}/contacts/{customerId}/tags/remove")
    public Result<Map<String, Object>> removeTags(@PathVariable String vendor, @PathVariable String customerId,
                                                  @RequestBody Map<String, Object> body) {
        return Result.ok(syncs.changeTags(vendor, customerId, body, true), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:view")
    @GetMapping("/crm/{vendor}/contacts/{customerId}/tags")
    public Result<Map<String, Object>> queryTags(@PathVariable String vendor, @PathVariable String customerId) {
        return Result.ok(syncs.tags(vendor, customerId), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:edit")
    @PostMapping("/crm/{vendor}/campaigns/{campaignId}/send")
    public Result<Map<String, Object>> sendCampaign(@PathVariable String vendor, @PathVariable String campaignId,
                                                    @RequestBody Map<String, Object> body) {
        return Result.ok(syncs.campaign(vendor, campaignId, body), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:edit")
    @PostMapping("/crm/{vendor}/track-event")
    public Result<Map<String, Object>> trackEvent(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        return Result.ok(syncs.event(vendor, body), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:edit")
    @PostMapping("/crm/{vendor}/sync-product")
    public Result<Map<String, Object>> syncProduct(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        return Result.ok(syncs.product(vendor, body), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:view")
    @GetMapping("/crm/{vendor}/sync-records/product/{sku}")
    public Result<List<Map<String, Object>>> listProductSyncRecords(
            @PathVariable String vendor, @PathVariable String sku) {
        return Result.ok(syncs.productHistory(vendor, sku), TraceContext.getOrCreate());
    }

    // ========== CRM Sync Records ==========

    @RequirePermission("ic:adp:view")
    @GetMapping("/crm/{vendor}/sync-records")
    public Result<PageResult<Map<String, Object>>> listSyncRecords(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.ok(syncs.records(vendor, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:view")
    @GetMapping("/crm/sync-summary/{vendor}")
    public Result<Map<String, Object>> syncSummary(@PathVariable String vendor) {
        return Result.ok(syncs.summary(vendor), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:edit")
    @PostMapping("/crm/{vendor}/sync-retry/{id}")
    public Result<Map<String, Object>> retrySyncRecord(@PathVariable String vendor, @PathVariable Long id) {
        return Result.ok(syncs.retry(vendor, id), TraceContext.getOrCreate());
    }

    // ========== CRM Segments (Tag/Group definitions) ==========

    @RequirePermission("ic:adp:view")
    @GetMapping("/crm/{vendor}/segments")
    public Result<PageResult<Map<String, Object>>> listSegments(
            @PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Map<String, Object>> list = crmSegmentRepository.findByVendorOrderByNameAsc(vendor).stream()
                .map(this::toSegmentMap).collect(Collectors.toList());
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adp:edit")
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

    @RequirePermission("ic:adp:edit")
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

    @RequirePermission("ic:adp:edit")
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

    @PostMapping("/crm/webhook/{vendor}")
    public Result<Map<String, Object>> receiveWebhook(@PathVariable String vendor, @RequestBody Map<String, Object> body) {
        log.info("CRM webhook received");
        String eventType = (String) body.get("eventType");
        String customerId = (String) body.get("customerId");

        // Record webhook event as sync record
        CrmSyncRecord record = new CrmSyncRecord();
        record.setVendor(vendor);
        record.setCustomerId(customerId != null ? customerId : "UNKNOWN");
        record.setSyncType(eventType != null ? eventType : "WEBHOOK");
        record.setDirection("CRM_TO_CE");
        record.setStatus("RECEIVED");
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

}
