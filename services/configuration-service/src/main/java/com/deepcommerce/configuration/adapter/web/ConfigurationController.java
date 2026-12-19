package com.deepcommerce.configuration.adapter.web;

import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.configuration.application.service.ConfigurationService;
import com.deepcommerce.configuration.domain.entity.ComplianceRule;
import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import com.deepcommerce.configuration.domain.entity.FeatureFlag;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/configuration")
@RequiredArgsConstructor
public class ConfigurationController {
    private final ConfigurationService service;

    @GetMapping("/flags")
    public Result<PageResult<FeatureFlag>> listFlags(Pageable pageable) {
        return Result.ok(PageResult.of(service.listFlags(pageable)), TraceContext.getOrCreate());
    }

    @PostMapping("/flags")
    public Result<FeatureFlag> saveFlag(@RequestBody FeatureFlag flag) {
        return Result.ok(service.saveFlag(flag), TraceContext.getOrCreate());
    }

    @GetMapping("/flags/{id}")
    public Result<FeatureFlag> getFlag(@PathVariable Long id) {
        return Result.ok(service.findFlagById(id), TraceContext.getOrCreate());
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Result<Void>> denied(ResponseStatusException failure) {
        return ResponseEntity.status(failure.getStatusCode()).cacheControl(CacheControl.noStore())
                .body(Result.error(Integer.toString(failure.getStatusCode().value()), "Configuration request rejected"));
    }

    @GetMapping("/entries")
    public Result<PageResult<ConfigEntry>> listConfigs(Pageable pageable) {
        return Result.ok(PageResult.of(service.listConfigs(pageable)), TraceContext.getOrCreate());
    }

    @PostMapping("/entries")
    public Result<ConfigEntry> saveConfig(@RequestBody ConfigEntry entry) {
        return Result.ok(service.saveConfig(entry), TraceContext.getOrCreate());
    }

    @GetMapping("/entries/{id}")
    public Result<ConfigEntry> getConfig(@PathVariable("id") Long id) {
        return Result.ok(service.findConfigById(id), TraceContext.getOrCreate());
    }

    @GetMapping("/compliance-rules")
    public Result<PageResult<ComplianceRule>> listRules(Pageable pageable) {
        return Result.ok(PageResult.of(service.listRules(pageable)), TraceContext.getOrCreate());
    }

    @PostMapping("/compliance-rules")
    public Result<ComplianceRule> saveRule(@RequestBody ComplianceRule rule) {
        return Result.ok(service.saveRule(rule), TraceContext.getOrCreate());
    }

    @GetMapping("/compliance-rules/{id}")
    public Result<ComplianceRule> getRule(@PathVariable Long id) {
        return Result.ok(service.findRuleById(id), TraceContext.getOrCreate());
    }
}
