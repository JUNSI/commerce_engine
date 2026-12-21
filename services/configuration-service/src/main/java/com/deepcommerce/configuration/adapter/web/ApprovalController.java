package com.deepcommerce.configuration.adapter.web;

import com.deepcommerce.configuration.application.service.ApprovalService;
import com.deepcommerce.configuration.domain.entity.ApprovalInstance;
import com.deepcommerce.configuration.domain.entity.ApprovalStep;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@Profile("legacy-config")
@RequestMapping("/api/v1/approvals")
@RequiredArgsConstructor
public class ApprovalController {

    private final ApprovalService approvalService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Result<ApprovalInstance> start(@RequestBody Map<String, Object> request) {
        ApprovalInstance instance = approvalService.startApproval(
                (String) request.get("chainCode"),
                (String) request.get("targetType"),
                (String) request.get("targetId"),
                (String) request.get("initiator"),
                (String) request.getOrDefault("reason", ""),
                (Map<String, Object>) request.getOrDefault("context", Map.of())
        );
        return Result.ok(instance, TraceContext.getOrCreate());
    }

    @PostMapping("/{instanceNo}/approve")
    public Result<ApprovalInstance> approve(@PathVariable String instanceNo,
                                             @RequestBody Map<String, String> request) {
        ApprovalInstance instance = approvalService.approve(
                instanceNo,
                request.get("actor"),
                request.getOrDefault("comment", "")
        );
        return Result.ok(instance, TraceContext.getOrCreate());
    }

    @PostMapping("/{instanceNo}/reject")
    public Result<ApprovalInstance> reject(@PathVariable String instanceNo,
                                            @RequestBody Map<String, String> request) {
        ApprovalInstance instance = approvalService.reject(
                instanceNo,
                request.get("actor"),
                request.getOrDefault("comment", "")
        );
        return Result.ok(instance, TraceContext.getOrCreate());
    }

    @PostMapping("/{instanceNo}/delegate")
    public Result<ApprovalInstance> delegate(@PathVariable String instanceNo,
                                              @RequestBody Map<String, String> request) {
        ApprovalInstance instance = approvalService.delegate(
                instanceNo,
                request.get("actor"),
                request.get("delegatee")
        );
        return Result.ok(instance, TraceContext.getOrCreate());
    }

    @GetMapping("/{instanceNo}")
    public Result<ApprovalInstance> get(@PathVariable String instanceNo) {
        return Result.ok(approvalService.getByInstanceNo(instanceNo), TraceContext.getOrCreate());
    }

    @GetMapping("/{instanceNo}/steps")
    public Result<List<ApprovalStep>> getSteps(@PathVariable String instanceNo) {
        ApprovalInstance instance = approvalService.getByInstanceNo(instanceNo);
        return Result.ok(approvalService.getSteps(instance.getId()), TraceContext.getOrCreate());
    }

    @GetMapping
    public Result<Page<ApprovalInstance>> list(
            @RequestParam(name = "initiator", required = false) String initiator,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        Pageable pageable = PageRequest.of(page, size);
        if (initiator != null) {
            return Result.ok(approvalService.listByInitiator(initiator, pageable), TraceContext.getOrCreate());
        }
        if (status != null) {
            return Result.ok(approvalService.listByStatus(status, pageable), TraceContext.getOrCreate());
        }
        return Result.ok(Page.empty(pageable), TraceContext.getOrCreate());
    }
}
