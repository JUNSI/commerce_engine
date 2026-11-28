package com.deepcommerce.notification.adapter.web;

import com.deepcommerce.notification.application.service.NotificationTemplateService;
import com.deepcommerce.notification.domain.entity.NotificationTemplate;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/notification-templates")
@RequiredArgsConstructor
public class NotificationTemplateController {
    private final NotificationTemplateService service;

    @GetMapping
    public Result<Page<NotificationTemplate>> list(Pageable pageable) {
        return Result.ok(service.list(pageable), TraceContext.getOrCreate());
    }

    @GetMapping("/active")
    public Result<List<NotificationTemplate>> active() {
        return Result.ok(service.findActive(), TraceContext.getOrCreate());
    }

    @GetMapping("/{id}")
    public Result<NotificationTemplate> get(@PathVariable Long id) {
        return Result.ok(service.findById(id), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<NotificationTemplate> create(@RequestBody NotificationTemplate template) {
        return Result.ok(service.create(template), TraceContext.getOrCreate());
    }

    @PutMapping("/{id}")
    public Result<NotificationTemplate> update(@PathVariable Long id, @RequestBody NotificationTemplate template) {
        return Result.ok(service.update(id, template), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/render")
    public Result<String> render(@PathVariable Long id, @RequestBody java.util.Map<String, Object> context) {
        return Result.ok(service.render(id, context), TraceContext.getOrCreate());
    }
}
