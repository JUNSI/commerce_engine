package com.deepcommerce.campaign.adapter.web;

import com.deepcommerce.campaign.application.service.CampaignService;
import com.deepcommerce.campaign.domain.entity.Campaign;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/campaigns")
@RequiredArgsConstructor
public class CampaignController {
    private final CampaignService service;

    @GetMapping("/{id}")
    public Result<Campaign> get(@PathVariable Long id) {
        return Result.ok(service.findById(id), TraceContext.getOrCreate());
    }

    @GetMapping("/no/{campaignNo}")
    public Result<Campaign> getByNo(@PathVariable String campaignNo) {
        return Result.ok(service.findByCampaignNo(campaignNo), TraceContext.getOrCreate());
    }

    @GetMapping
    public Result<Page<Campaign>> list(Pageable pageable) {
        return Result.ok(service.list(pageable), TraceContext.getOrCreate());
    }

    @GetMapping("/active")
    public Result<List<Campaign>> listActive() {
        return Result.ok(service.findActiveCampaigns(), TraceContext.getOrCreate());
    }

    @GetMapping("/type/{type}")
    public Result<List<Campaign>> listByType(@PathVariable String type) {
        return Result.ok(service.findByType(type), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<Campaign> create(@RequestBody Campaign campaign) {
        return Result.ok(service.create(campaign), TraceContext.getOrCreate());
    }

    @PutMapping("/{id}")
    public Result<Campaign> update(@PathVariable Long id, @RequestBody Campaign update) {
        return Result.ok(service.update(id, update), TraceContext.getOrCreate());
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok(null, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/use")
    public Result<Campaign> incrementUsage(@PathVariable Long id) {
        return Result.ok(service.incrementUsage(id), TraceContext.getOrCreate());
    }

    @GetMapping("/{id}/discount")
    public Result<BigDecimal> calculateDiscount(@PathVariable Long id, @RequestParam BigDecimal orderAmount) {
        return Result.ok(service.calculateDiscount(id, orderAmount), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/publish")
    public Result<Campaign> publish(@PathVariable Long id) {
        return Result.ok(service.publish(id), TraceContext.getOrCreate());
    }

    @GetMapping("/applicable")
    public Result<List<Campaign>> findApplicable(
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) String boutiqueCode,
            @RequestParam(required = false) String customerSegment,
            @RequestParam(required = false) List<String> skus) {
        return Result.ok(service.findApplicableCampaigns(channel, boutiqueCode, customerSegment, skus), TraceContext.getOrCreate());
    }

    @GetMapping("/pre-sale")
    public Result<List<Campaign>> listPreSale() {
        return Result.ok(service.findPreSaleCampaigns(), TraceContext.getOrCreate());
    }

    // ===== Public-facing CMS APIs (no auth required) =====

    @GetMapping("/public")
    public Result<List<Campaign>> listPublic(
            @RequestParam(required = false) String status) {
        return Result.ok(service.findPublicCampaigns(status), TraceContext.getOrCreate());
    }

    @GetMapping("/public/featured")
    public Result<List<Campaign>> listFeatured() {
        return Result.ok(service.findFeaturedCampaigns(), TraceContext.getOrCreate());
    }

    @GetMapping("/public/no/{campaignNo}")
    public Result<Campaign> getPublicByNo(@PathVariable String campaignNo) {
        Campaign campaign = service.findByCampaignNo(campaignNo);
        service.incrementViewCount(campaign.getId());
        return Result.ok(campaign, TraceContext.getOrCreate());
    }

    @GetMapping("/{id}/share")
    public Result<Map<String, Object>> getShareInfo(@PathVariable Long id) {
        Campaign c = service.findById(id);
        Map<String, Object> share = new java.util.HashMap<>();
        share.put("campaignNo", c.getCampaignNo());
        share.put("name", c.getName());
        share.put("shareTitle", c.getShareTitle());
        share.put("shareImage", c.getShareImage());
        share.put("shareDesc", c.getShareDesc());
        share.put("coverImage", c.getCoverImage());
        share.put("cmsPageUrl", c.getCmsPageUrl());
        return Result.ok(share, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/enroll")
    public Result<Campaign> enroll(@PathVariable Long id) {
        return Result.ok(service.incrementEnrollCount(id), TraceContext.getOrCreate());
    }
}
