package com.deepcommerce.notification.adapter.web;

import com.deepcommerce.notification.application.service.NotificationService;
import com.deepcommerce.notification.domain.entity.Notification;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {
    private final NotificationService service;

    @GetMapping("/{id}")
    public Result<Notification> get(@PathVariable Long id) {
        return Result.ok(service.findById(id), TraceContext.getOrCreate());
    }

    @GetMapping("/no/{notificationNo}")
    public Result<Notification> getByNo(@PathVariable String notificationNo) {
        return Result.ok(service.findByNotificationNo(notificationNo), TraceContext.getOrCreate());
    }

    @GetMapping("/customer/{customerId}")
    public Result<Page<Notification>> listByCustomer(@PathVariable String customerId, Pageable pageable) {
        return Result.ok(service.listByCustomer(customerId, pageable), TraceContext.getOrCreate());
    }

    @GetMapping("/order/{orderNo}")
    public Result<List<Notification>> listByOrder(@PathVariable String orderNo) {
        return Result.ok(service.findByOrderNo(orderNo), TraceContext.getOrCreate());
    }

    @GetMapping("/pending-retries")
    public Result<List<Notification>> pendingRetries() {
        return Result.ok(service.findPendingRetries(), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<Notification> create(@RequestBody Map<String, Object> request) {
        String channel = (String) request.get("channel");
        String recipient = (String) request.get("recipient");
        String templateCode = (String) request.get("templateCode");
        String customerId = (String) request.get("customerId");
        String orderNo = (String) request.get("orderNo");
        @SuppressWarnings("unchecked")
        Map<String, Object> variables = (Map<String, Object>) request.get("variables");
        return Result.ok(service.create(channel, recipient, templateCode, customerId, orderNo, variables), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/sent")
    public Result<Notification> markSent(@PathVariable Long id, @RequestParam String externalMessageId) {
        return Result.ok(service.markSent(id, externalMessageId), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/read")
    public Result<Notification> markRead(@PathVariable Long id) {
        return Result.ok(service.markRead(id), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/fail")
    public Result<Notification> recordFailure(@PathVariable Long id, @RequestParam String errorMessage) {
        return Result.ok(service.recordFailure(id, errorMessage), TraceContext.getOrCreate());
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok(null, TraceContext.getOrCreate());
    }
}
