package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.domain.adapter.PendingEvent;
import com.deepcommerce.adminbff.domain.adapter.PendingEventRepository;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/admin/api/v1/pending-events")
@RequiredArgsConstructor
public class PendingEventController {

    private final PendingEventRepository repository;

    @RequirePermission("ic:adapter:view")
    @GetMapping
    public Result<PageResult<PendingEvent>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String eventType) {
        Page<PendingEvent> result = repository.findAll(
                (root, query, cb) -> {
                    var p = cb.conjunction();
                    if (status != null && !status.isEmpty()) {
                        p = cb.and(p, cb.equal(root.get("status"), status));
                    }
                    if (eventType != null && !eventType.isEmpty()) {
                        p = cb.and(p, cb.equal(root.get("eventType"), eventType));
                    }
                    return p;
                },
                PageRequest.of(page, size, Sort.by("createdAt").descending()));
        return Result.ok(new PageResult<>(result.getContent(), (int) result.getTotalElements(), page, size, result.hasNext()), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/{id}")
    public Result<PendingEvent> get(@PathVariable Long id) {
        return repository.findById(id)
                .map(r -> Result.ok(r, TraceContext.getOrCreate()))
                .orElseGet(() -> Result.ok(null, TraceContext.getOrCreate()));
    }

    @RequirePermission("ic:adapter:config")
    @PostMapping
    public Result<PendingEvent> create(@RequestBody PendingEvent event) {
        event.setStatus("PENDING");
        event.setRetryCount(0);
        event.setNextRetryAt(LocalDateTime.now().plusSeconds(30));
        return Result.ok(repository.save(event), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:dlq:retry")
    @PostMapping("/{id}/retry")
    public Result<PendingEvent> manualRetry(@PathVariable Long id) {
        PendingEvent event = repository.findById(id).orElseThrow();
        event.setRetryCount(event.getRetryCount() + 1);
        event.setNextRetryAt(LocalDateTime.now().plusSeconds(30));
        event.setStatus("RETRYING");
        return Result.ok(repository.save(event), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:config")
    @PostMapping("/{id}/cancel")
    public Result<PendingEvent> cancel(@PathVariable Long id) {
        PendingEvent event = repository.findById(id).orElseThrow();
        event.setStatus("CANCELLED");
        event.setResolvedAt(LocalDateTime.now());
        return Result.ok(repository.save(event), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/summary")
    public Result<Map<String, Long>> summary() {
        return Result.ok(Map.of(
                "pending", repository.countByStatus("PENDING"),
                "retrying", repository.countByStatus("RETRYING"),
                "failed", repository.countByStatus("FAILED"),
                "cancelled", repository.countByStatus("CANCELLED")
        ), TraceContext.getOrCreate());
    }
}