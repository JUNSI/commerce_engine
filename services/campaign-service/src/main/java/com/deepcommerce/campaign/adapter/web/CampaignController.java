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
}
