package com.deepcommerce.configuration.adapter.web;

import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.configuration.application.service.ConfigurationService;
import com.deepcommerce.configuration.application.service.WorkspaceTokenService;
import com.deepcommerce.configuration.domain.entity.ComplianceRule;
import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import com.deepcommerce.configuration.domain.entity.FeatureFlag;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

/**
 * Legacy configuration read facade. Mutating configuration entry/flag paths are retired
 * because they bypassed typed definitions, Group hard constraints and external master-data
 * read-only rules; all writes must use /api/v1/config/items or the HTTP-governed
 * policy-release API. Reads remain for compatibility only and require authentication.
 */
@RestController
@Profile("legacy-config")
@RequestMapping("/api/v1/configuration")
@RequiredArgsConstructor
public class ConfigurationController {
    private final ConfigurationService service;
    private final WorkspaceTokenService tokenService;

    private void requireAuth(String authorization) {
        tokenService.verify(authorization);
    }

    private DcException retiredWrite() {
        return new DcException(DcErrorCode.FORBIDDEN,
            "Legacy configuration write path is retired; use /api/v1/config/items with typed definitions and Group constraints");
    }

    @GetMapping("/flags")
    public Result<PageResult<FeatureFlag>> listFlags(Pageable pageable,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAuth(authorization);
        return Result.ok(PageResult.of(service.listFlags(pageable)), TraceContext.getOrCreate());
    }

    @PostMapping("/flags")
    public Result<FeatureFlag> saveFlag(@RequestBody FeatureFlag flag,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAuth(authorization);
        throw retiredWrite();
    }

    @GetMapping("/flags/{id}")
    public Result<FeatureFlag> getFlag(@PathVariable Long id,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAuth(authorization);
        return Result.ok(service.findFlagById(id), TraceContext.getOrCreate());
    }

    @GetMapping("/entries")
    public Result<PageResult<ConfigEntry>> listConfigs(Pageable pageable,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAuth(authorization);
        return Result.ok(PageResult.of(service.listConfigs(pageable)), TraceContext.getOrCreate());
    }

    @PostMapping("/entries")
    public Result<ConfigEntry> saveConfig(@RequestBody ConfigEntry entry,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAuth(authorization);
        throw retiredWrite();
    }

    @GetMapping("/entries/{id}")
    public Result<ConfigEntry> getConfig(@PathVariable Long id,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAuth(authorization);
        return Result.ok(service.findConfigById(id), TraceContext.getOrCreate());
    }

    @GetMapping("/compliance-rules")
    public Result<PageResult<ComplianceRule>> listRules(Pageable pageable,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAuth(authorization);
        return Result.ok(PageResult.of(service.listRules(pageable)), TraceContext.getOrCreate());
    }

    @PostMapping("/compliance-rules")
    public Result<ComplianceRule> saveRule(@RequestBody ComplianceRule rule,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAuth(authorization);
        throw new DcException(DcErrorCode.FORBIDDEN,
            "Legacy compliance rule writes are retired; use governed compliance administration");
    }

    @GetMapping("/compliance-rules/{id}")
    public Result<ComplianceRule> getRule(@PathVariable Long id,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        requireAuth(authorization);
        return Result.ok(service.findRuleById(id), TraceContext.getOrCreate());
    }
}
