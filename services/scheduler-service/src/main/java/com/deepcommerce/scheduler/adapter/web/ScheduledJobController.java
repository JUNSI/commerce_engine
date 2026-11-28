package com.deepcommerce.scheduler.adapter.web;

import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.scheduler.application.service.ScheduledJobService;
import com.deepcommerce.scheduler.domain.entity.JobExecutionRecord;
import com.deepcommerce.scheduler.domain.entity.ScheduledJob;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/schedulers")
@RequiredArgsConstructor
public class ScheduledJobController {
    private final ScheduledJobService service;

    @GetMapping("/{id}")
    public Result<ScheduledJob> get(@PathVariable Long id) {
        return Result.ok(service.findById(id), TraceContext.getOrCreate());
    }

    @GetMapping
    public Result<List<ScheduledJob>> list(@RequestParam(required = false) String status) {
        return Result.ok(service.listByStatus(status), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<ScheduledJob> create(@RequestBody JobCreateRequest req) {
        ScheduledJob job = service.create(req.jobName(), req.jobType(), req.cronExpression(),
                req.nextRunAt(), req.payload(), req.maxRetries());
        return Result.ok(job, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/cancel")
    public Result<ScheduledJob> cancel(@PathVariable Long id) {
        return Result.ok(service.cancel(id), TraceContext.getOrCreate());
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok(null, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/trigger")
    public Result<Long> trigger(@PathVariable Long id, @RequestHeader(value = "X-User-Id", defaultValue = "system") String userId) {
        Long executionId = service.triggerManually(id, userId);
        return Result.ok(executionId, TraceContext.getOrCreate());
    }

    @GetMapping("/{id}/executions")
    public Result<List<JobExecutionRecord>> executions(@PathVariable Long id) {
        return Result.ok(service.listExecutions(id), TraceContext.getOrCreate());
    }

    public record JobCreateRequest(String jobName, String jobType, String cronExpression,
                                    LocalDateTime nextRunAt, String payload, Integer maxRetries) {}
}
